"""Assembles Jonbrix sales forecasts (Prophet + SSA) and hybrid stock predictions.

Strictly excludes Voided/Refunded sales, Archived/Deleted/Purged records,
and Service items from physical stock predictions.
"""

from __future__ import annotations

import logging
import math
from datetime import date, datetime, timedelta
from typing import Any, Dict, List, Literal, Optional, Tuple, cast
from zoneinfo import ZoneInfo

import numpy as np

from models import (
    CriticalStockItem,
    ForecastSeriesPoint,
    ProductForecastItem,
    SalesForecastResponse,
    StockHorizonPrediction,
    StockPredictionResponse,
    StockRiskAnalysisPoint,
    StockRiskStats,
)
from services.prophet_timeseries import run_prophet_daily_forecast

log = logging.getLogger("jonbrix.analytics_engine")

PH_TZ = ZoneInfo("Asia/Manila")
PRODUCT_PROPHET_MIN_DAYS = 60
PRODUCT_PROPHET_MIN_ACTIVE_DAYS = 15
BACKTEST_MIN_HISTORY_DAYS = 90
BACKTEST_HOLDOUT_DAYS = 30

# Type alias for cached per-product Prophet results within a single run:
# product_id -> (prophet_daily, prophet_confidence) or None if ineligible/failed
ProphetProductCache = Dict[int, Optional[Tuple[float, float]]]


def today_ph() -> date:
    """Single timezone source (Asia/Manila) used across Python and PostgreSQL queries."""
    return datetime.now(PH_TZ).date()


def _trim_leading_zeros(start: date, actuals: List[float]) -> Tuple[date, List[float]]:
    """Removes leading zeros prior to the first positive sale; returns (start, []) if none."""
    for idx, val in enumerate(actuals):
        if val > 0:
            return start + timedelta(days=idx), actuals[idx:]
    return start, []


def _clean_gaps(actuals: List[float]) -> List[Optional[float]]:
    """Marks isolated zero-sale days next to positive sales as None (closed-day gap)."""
    cleaned: List[Optional[float]] = []
    n = len(actuals)
    for i, val in enumerate(actuals):
        if val <= 0:
            prev_val = actuals[i - 1] if i > 0 else 0.0
            next_val = actuals[i + 1] if i < n - 1 else 0.0
            if prev_val > 0 or next_val > 0:
                cleaned.append(None)
            else:
                cleaned.append(0.0)
        else:
            cleaned.append(float(val))
    return cleaned


def _enforce_bounds(fc: float, lo: float, hi: float) -> Tuple[float, float, float]:
    """Guarantees 0 <= lower_bound <= forecast_sales <= upper_bound."""
    fc_c = float(max(0.0, fc))
    lo_c = float(min(fc_c, max(0.0, lo)))
    hi_c = float(max(fc_c, hi))
    return fc_c, lo_c, hi_c


def load_daily_product_sales(cur, product_id: int, days: int) -> Tuple[date, List[float]]:
    """Returns (start_date, daily_quantities) for a physical product ending yesterday, net of returns."""
    # Schema verified in V1__init_schema.sql: customer_returns.invoice_id references sales(invoice_id).
    today = today_ph()
    cur.execute(
        """
        SELECT s.invoice_date AS d, COALESCE(SUM(si.quantity), 0)::float AS qty
        FROM sales s
        JOIN sold_items si ON s.invoice_id = si.invoice_id
        WHERE si.product_id = %s
          AND s.status = 'Completed'
          AND s.invoice_date >= %s::date - (%s * INTERVAL '1 day')
          AND s.invoice_date < %s::date
        GROUP BY s.invoice_date
        """,
        (product_id, today, days, today),
    )
    sales_rows = cur.fetchall()

    # Join to sales and require s.status = 'Completed' so that if an entire sale
    # was marked 'Refunded' (and already excluded from Completed sales above),
    # we do not deduct its returned items a second time.
    cur.execute(
        """
        SELECT cr.return_date AS d, COALESCE(SUM(cri.quantity), 0)::float AS qty
        FROM customer_returns cr
        JOIN customer_return_items cri ON cr.return_id = cri.return_id
        JOIN sales s ON s.invoice_id = cr.invoice_id
        WHERE cri.product_id = %s
          AND s.status = 'Completed'
          AND cr.deleted_at IS NULL
          AND cr.purged_at IS NULL
          AND cr.status NOT IN ('Rejected', 'Voided', 'Archived')
          AND cr.return_date >= %s::date - (%s * INTERVAL '1 day')
          AND cr.return_date < %s::date
        GROUP BY cr.return_date
        """,
        (product_id, today, days, today),
    )
    return_rows = cur.fetchall()

    by_day: Dict[date, float] = {}
    for r in sales_rows:
        by_day[r["d"]] = by_day.get(r["d"], 0.0) + float(r["qty"] or 0)
    for r in return_rows:
        by_day[r["d"]] = by_day.get(r["d"], 0.0) - float(r["qty"] or 0)

    # Exact `days`-day window ending yesterday (excludes incomplete current day)
    base_start = today - timedelta(days=days)
    full_actuals = [max(0.0, float(by_day.get(base_start + timedelta(days=i), 0.0))) for i in range(days)]
    return base_start, full_actuals


def load_daily_revenue(cur, days: int) -> Tuple[date, List[float]]:
    """Returns (start_date, daily_revenue) from completed sales ending yesterday, net of refunds."""
    today = today_ph()
    cur.execute(
        """
        SELECT invoice_date AS d, COALESCE(SUM(total_amount), 0)::float AS revenue
        FROM v_sales_summary
        WHERE status = 'Completed'
          AND invoice_date >= %s::date - (%s * INTERVAL '1 day')
          AND invoice_date < %s::date
        GROUP BY invoice_date
        """,
        (today, days, today),
    )
    sales_rows = cur.fetchall()

    # Join to sales and require s.status = 'Completed' to prevent double-deduction
    # when a refunded sale has already been excluded from Completed revenue.
    cur.execute(
        """
        SELECT cr.return_date AS d, COALESCE(SUM(cr.refund_amount), 0)::float AS refund
        FROM customer_returns cr
        JOIN sales s ON s.invoice_id = cr.invoice_id
        WHERE s.status = 'Completed'
          AND cr.deleted_at IS NULL
          AND cr.purged_at IS NULL
          AND cr.status NOT IN ('Rejected', 'Voided', 'Archived')
          AND cr.return_date >= %s::date - (%s * INTERVAL '1 day')
          AND cr.return_date < %s::date
        GROUP BY cr.return_date
        """,
        (today, days, today),
    )
    return_rows = cur.fetchall()

    by_day: Dict[date, float] = {}
    for r in sales_rows:
        by_day[r["d"]] = by_day.get(r["d"], 0.0) + float(r["revenue"] or 0)
    for r in return_rows:
        by_day[r["d"]] = by_day.get(r["d"], 0.0) - float(r["refund"] or 0)

    # Exact `days`-day window ending yesterday (future forecast starts today)
    base_start = today - timedelta(days=days)
    full_actuals = [max(0.0, float(by_day.get(base_start + timedelta(days=i), 0.0))) for i in range(days)]

    first_sale_idx = None
    for i, val in enumerate(full_actuals):
        if val > 1.0:
            first_sale_idx = i
            break

    if first_sale_idx is None:
        return today - timedelta(days=1), [0.0]

    trimmed_actuals = full_actuals[first_sale_idx:]
    actual_start = base_start + timedelta(days=first_sale_idx)
    return actual_start, trimmed_actuals


def backtest_accuracy(
    actuals: List[float],
    holdout: int = BACKTEST_HOLDOUT_DAYS,
    start: Optional[date] = None,
) -> Optional[float]:
    """Out-of-sample WAPE accuracy over the last `holdout` days using the same SSA + Prophet pipeline."""
    if len(actuals) < BACKTEST_MIN_HISTORY_DAYS or holdout <= 0 or len(actuals) <= holdout:
        return None

    train_series = actuals[:-holdout]
    test_series = actuals[-holdout:]
    total_actual = float(sum(max(0.0, v) for v in test_series))
    if total_actual <= 0.0:
        return None

    base_start = start if start is not None else (today_ph() - timedelta(days=len(actuals)))
    trimmed_start, trimmed_train = _trim_leading_zeros(base_start, train_series)
    if not trimmed_train:
        return None

    # Apply the exact same gap-cleaning used by build_sales_series
    cleaned_train = _clean_gaps(trimmed_train)
    prophet_train = [v if v is not None else float("nan") for v in cleaned_train]
    res = run_prophet_daily_forecast(
        trimmed_start,
        len(prophet_train),
        prophet_train,
        forecast_periods=holdout,
    )
    if res is None:
        return None

    fyhat = res[11]
    if len(fyhat) < holdout:
        return None

    preds = np.maximum(0.0, fyhat[:holdout])
    abs_err = float(sum(abs(float(a) - float(p)) for a, p in zip(test_series, preds)))
    wape_pct = (abs_err / total_actual) * 100.0
    accuracy = max(0.0, min(100.0, 100.0 - wape_pct))
    return round(accuracy, 1)


def _rolling_mean_series(
    start: date, days: int, actuals: List[float]
) -> Tuple[List[ForecastSeriesPoint], Optional[float], Optional[float], str]:
    window = min(7, len(actuals)) or 1
    series: List[ForecastSeriesPoint] = []

    for i in range(days):
        d = start + timedelta(days=i)
        a = actuals[i]
        lo_idx = max(0, i - window + 1)
        chunk = actuals[lo_idx : i + 1]
        raw_fc = sum(chunk) / len(chunk)
        margin = max(raw_fc * 0.12, 1.0)
        fc_val, lo_val, hi_val = _enforce_bounds(raw_fc, raw_fc - margin, raw_fc + margin)

        series.append(
            ForecastSeriesPoint(
                date=d.isoformat(),
                actual_sales=a,
                forecast_sales=fc_val,
                lower_bound=lo_val,
                upper_bound=hi_val,
                smoothed_sales=fc_val,
            )
        )

    last_fc = (series[-1].smoothed_sales or 0.0) if series else 0.0
    margin = max(last_fc * 0.15, 2.0)
    fc_fut, lo_fut, hi_fut = _enforce_bounds(last_fc, last_fc - margin, last_fc + margin)

    # Future horizon starts at start + days (= today when history ends yesterday)
    for i in range(30):
        d = start + timedelta(days=days + i)
        series.append(
            ForecastSeriesPoint(
                date=d.isoformat(),
                actual_sales=None,
                forecast_sales=fc_fut,
                lower_bound=lo_fut,
                upper_bound=hi_fut,
                smoothed_sales=fc_fut,
                event_icon="ai_predicted",
            )
        )

    next_30d_fc = fc_fut * 30.0
    half = len(actuals) // 2
    first = actuals[:half] if half else actuals
    second = actuals[half:]
    m1 = sum(first) / len(first) if first else 0.0
    m2 = sum(second) / len(second) if second else 0.0
    if m2 > m1 * 1.05:
        trend = "up"
    elif m2 < m1 * 0.95:
        trend = "down"
    else:
        trend = "flat"
    return series, next_30d_fc, None, trend


def build_sales_series(
    start: date, days: int, actuals: List[float]
) -> Tuple[List[ForecastSeriesPoint], str, Optional[float], Optional[float], str]:
    cleaned_actuals = _clean_gaps(actuals)
    prophet_y = [v if v is not None else float("nan") for v in cleaned_actuals]
    prophet = run_prophet_daily_forecast(start, days, prophet_y)

    # Only accept Prophet output when a non-empty future horizon was actually generated
    if prophet is not None and len(prophet[11]) > 0:
        (
            yhat,
            yhat_lo,
            yhat_hi,
            tr,
            wk,
            yr,
            seas,
            hols,
            next_30d,
            acc,
            trend_dir,
            fyhat,
            flo,
            fhi,
            ftrend,
            fwk,
            fyr,
            fseas,
            fhols,
            _denoised_y,
        ) = prophet

        fa: Optional[float] = None
        try:
            acc_f = float(acc)
            fa = None if math.isnan(acc_f) else round(acc_f, 1)
        except (TypeError, ValueError):
            pass

        series: List[ForecastSeriesPoint] = []
        for i in range(days):
            d = start + timedelta(days=i)
            obs = cleaned_actuals[i]
            fc_val, lo_val, hi_val = _enforce_bounds(yhat[i], yhat_lo[i], yhat_hi[i])
            series.append(
                ForecastSeriesPoint(
                    date=d.isoformat(),
                    actual_sales=float(obs) if obs is not None else None,
                    forecast_sales=fc_val,
                    lower_bound=lo_val,
                    upper_bound=hi_val,
                    trend_component=float(tr[i]),
                    weekly_component=float(wk[i]),
                    yearly_component=float(yr[i]),
                    seasonal_component=float(seas[i]),
                    holidays_component=float(hols[i]),
                    smoothed_sales=float(tr[i]),
                )
            )

        for i in range(len(fyhat)):
            d = start + timedelta(days=days + i)
            fc_val, lo_val, hi_val = _enforce_bounds(fyhat[i], flo[i], fhi[i])
            series.append(
                ForecastSeriesPoint(
                    date=d.isoformat(),
                    actual_sales=None,
                    forecast_sales=fc_val,
                    lower_bound=lo_val,
                    upper_bound=hi_val,
                    trend_component=float(ftrend[i]),
                    weekly_component=float(fwk[i]),
                    yearly_component=float(fyr[i]),
                    seasonal_component=float(fseas[i]),
                    holidays_component=float(fhols[i]),
                    smoothed_sales=float(ftrend[i]),
                    event_icon="ai_predicted",
                )
            )
        return series, "prophet", round(next_30d, 2), fa, trend_dir

    series, next_fc, fa, trend = _rolling_mean_series(start, days, actuals)
    return series, "rolling_mean", round(next_fc or 0.0, 2), fa, trend


def load_sold_data(cur) -> Tuple[dict, dict, dict, dict, dict, dict]:
    """Returns net (sold_14d, sold_prev_14d, sold_30d, sold_365d, sold_total, first_dates) ending yesterday.

    Subtracts approved returns whose original sale is Completed so velocity uses the
    exact same net-sales basis as Prophet.
    """
    today = today_ph()
    cur.execute(
        """
        SELECT
            si.product_id,
            SUM(CASE WHEN s.invoice_date >= %s::date - INTERVAL '14 days' AND s.invoice_date < %s::date THEN si.quantity ELSE 0 END)::float AS qty_14d,
            SUM(CASE WHEN s.invoice_date >= %s::date - INTERVAL '28 days' AND s.invoice_date < %s::date - INTERVAL '14 days' THEN si.quantity ELSE 0 END)::float AS qty_prev_14d,
            SUM(CASE WHEN s.invoice_date >= %s::date - INTERVAL '30 days' AND s.invoice_date < %s::date THEN si.quantity ELSE 0 END)::float AS qty_30d,
            SUM(CASE WHEN s.invoice_date >= %s::date - INTERVAL '365 days' AND s.invoice_date < %s::date THEN si.quantity ELSE 0 END)::float AS qty_365d,
            SUM(si.quantity)::float AS qty_total,
            MIN(s.invoice_date) AS first_sale
        FROM sold_items si
        JOIN sales s ON si.invoice_id = s.invoice_id
        WHERE s.status = 'Completed'
          AND s.invoice_date >= %s::date - INTERVAL '3 years'
          AND s.invoice_date < %s::date
        GROUP BY si.product_id
        """,
        (today, today, today, today, today, today, today, today, today, today),
    )
    sales_rows = cur.fetchall()

    cur.execute(
        """
        SELECT
            cri.product_id,
            SUM(CASE WHEN cr.return_date >= %s::date - INTERVAL '14 days' AND cr.return_date < %s::date THEN cri.quantity ELSE 0 END)::float AS ret_14d,
            SUM(CASE WHEN cr.return_date >= %s::date - INTERVAL '28 days' AND cr.return_date < %s::date - INTERVAL '14 days' THEN cri.quantity ELSE 0 END)::float AS ret_prev_14d,
            SUM(CASE WHEN cr.return_date >= %s::date - INTERVAL '30 days' AND cr.return_date < %s::date THEN cri.quantity ELSE 0 END)::float AS ret_30d,
            SUM(CASE WHEN cr.return_date >= %s::date - INTERVAL '365 days' AND cr.return_date < %s::date THEN cri.quantity ELSE 0 END)::float AS ret_365d,
            SUM(cri.quantity)::float AS ret_total
        FROM customer_return_items cri
        JOIN customer_returns cr ON cri.return_id = cr.return_id
        JOIN sales s ON s.invoice_id = cr.invoice_id
        WHERE s.status = 'Completed'
          AND cr.deleted_at IS NULL
          AND cr.purged_at IS NULL
          AND cr.status NOT IN ('Rejected', 'Voided', 'Archived')
          AND cr.return_date >= %s::date - INTERVAL '3 years'
          AND cr.return_date < %s::date
        GROUP BY cri.product_id
        """,
        (today, today, today, today, today, today, today, today, today, today),
    )
    return_rows = cur.fetchall()

    ret_by_pid = {r["product_id"]: r for r in return_rows}

    qty_14: Dict[int, float] = {}
    qty_prev_14: Dict[int, float] = {}
    qty_30: Dict[int, float] = {}
    qty_365: Dict[int, float] = {}
    qty_total: Dict[int, float] = {}
    first_dates: Dict[int, Any] = {}

    for r in sales_rows:
        pid = r["product_id"]
        ret = ret_by_pid.get(pid) or {}
        qty_14[pid] = max(0.0, float(r["qty_14d"] or 0) - float(ret.get("ret_14d") or 0))
        qty_prev_14[pid] = max(0.0, float(r["qty_prev_14d"] or 0) - float(ret.get("ret_prev_14d") or 0))
        qty_30[pid] = max(0.0, float(r["qty_30d"] or 0) - float(ret.get("ret_30d") or 0))
        qty_365[pid] = max(0.0, float(r["qty_365d"] or 0) - float(ret.get("ret_365d") or 0))
        qty_total[pid] = max(0.0, float(r["qty_total"] or 0) - float(ret.get("ret_total") or 0))
        first_dates[pid] = r["first_sale"]

    return qty_14, qty_prev_14, qty_30, qty_365, qty_total, first_dates


def load_product_90d_stats(
    cur,
    first_dates: Optional[Dict[int, date]] = None,
) -> Dict[int, Tuple[int, float]]:
    """Returns product_id -> (active_sales_days_90d, cv_including_zero_days) for confidence scoring.

    CV is computed over the full active window `N = min(90, days_since_first_sale)` including
    zero-sale days, so intermittent products have higher CV than steady products.
    """
    today = today_ph()
    cur.execute(
        """
        WITH daily AS (
            SELECT si.product_id, s.invoice_date, SUM(si.quantity)::float AS qty
            FROM sold_items si
            JOIN sales s ON si.invoice_id = s.invoice_id
            WHERE s.status = 'Completed'
              AND s.invoice_date >= %s::date - INTERVAL '90 days'
              AND s.invoice_date < %s::date
            GROUP BY si.product_id, s.invoice_date
        )
        SELECT
            product_id,
            COUNT(*)::int AS active_days,
            SUM(qty)::float AS sum_qty,
            SUM(qty * qty)::float AS sum_sq_qty,
            MIN(invoice_date) AS first_in_window
        FROM daily
        GROUP BY product_id
        """,
        (today, today),
    )
    stats: Dict[int, Tuple[int, float]] = {}
    for r in cur.fetchall():
        pid = r["product_id"]
        active_days = int(r["active_days"] or 0)
        sum_qty = float(r["sum_qty"] or 0.0)
        sum_sq = float(r["sum_sq_qty"] or 0.0)

        first_sale = (first_dates or {}).get(pid) or r.get("first_in_window")
        if isinstance(first_sale, str):
            first_sale = date.fromisoformat(first_sale[:10])
        if first_sale is not None:
            window_days = max(active_days, min(90, max(1, (today - first_sale).days)))
        else:
            window_days = max(active_days, 90)

        # Population mean & stddev across all `window_days` (zero-sale days contribute 0 to sum and sum_sq)
        mean_all = sum_qty / window_days if window_days > 0 else 0.0
        variance_all = max(0.0, (sum_sq / window_days) - (mean_all * mean_all)) if window_days > 0 else 0.0
        std_all = math.sqrt(variance_all)
        cv = (std_all / mean_all) if mean_all > 1e-6 else 1.5
        stats[pid] = (active_days, cv)
    return stats


def _compute_velocity_confidence(
    daily: float,
    active_days_90d: int,
    cv: float,
) -> float:
    """Computes non-Prophet confidence from 90-day active volume and variability, capped at 0.85."""
    if daily <= 0:
        return 0.15
    volume_score = min(1.0, active_days_90d / 45.0)
    stability_score = max(0.2, 1.0 - min(cv, 2.0) * 0.4)
    raw_conf = 0.25 + 0.60 * (0.65 * volume_score + 0.35 * stability_score)
    return round(min(0.85, max(0.20, raw_conf)), 2)


def compute_product_demand(
    cur,
    pid: int,
    stock: int,
    q14: float,
    q_prev14: float,
    q30: float,
    q365: float,
    sold_total: float,
    first_sale,
    rank: int,
    prophet_cache: Optional[ProphetProductCache] = None,
    stats_90d: Optional[Dict[int, Tuple[int, float]]] = None,
) -> Tuple[float, float, Optional[float], float, bool]:
    """Shared demand calculator for sales forecast and stock prediction.

    Returns (effective_daily, confidence, days_to_stockout, momentum_factor, use_prophet).
    """
    today = today_ph()
    # Data ends yesterday, so inclusive days from first_sale to yesterday = (today - first_sale).days
    if first_sale:
        if isinstance(first_sale, str):
            first_sale = date.fromisoformat(first_sale[:10])
        days_active = max(1, (today - first_sale).days)
        daily_all_time = sold_total / min(1095, days_active)
    else:
        days_active = 1
        daily_all_time = 0.0

    daily_14 = q14 / min(14, days_active)
    daily_30 = q30 / min(30, days_active)
    daily_365 = q365 / min(365, days_active)

    if stock <= 0:
        daily_velocity = (daily_30 * 0.25) + (daily_365 * 0.25) + (daily_all_time * 0.50)
    else:
        daily_velocity = daily_14 if daily_14 > 0 else (daily_30 if daily_30 > 0 else daily_all_time)

    # 2-week momentum factor (applied ONLY to velocity fallback, never on top of Prophet)
    if q_prev14 > 0:
        growth_ratio = q14 / q_prev14
        if growth_ratio >= 1.25:
            momentum_factor = 1.25
        elif growth_ratio >= 1.0:
            momentum_factor = 1.15
        elif growth_ratio >= 0.70:
            momentum_factor = 1.05
        else:
            momentum_factor = 0.85
    elif q14 > 0 and days_active >= 28:
        # Real sales restart after a quiet prior 14-day period (not a brand-new product)
        momentum_factor = 1.20
    else:
        momentum_factor = 1.00

    # Prophet fit for top 5 products meeting day-count & activity gates (cached per run)
    use_prophet = False
    prophet_daily = 0.0
    prophet_conf = 0.5

    if rank < 5:
        if prophet_cache is not None and pid in prophet_cache:
            cached = prophet_cache[pid]
            if cached is not None:
                prophet_daily, prophet_conf = cached
                use_prophet = True
        else:
            raw_start, raw_actuals = load_daily_product_sales(cur, pid, 730)
            trimmed_start, trimmed_actuals = _trim_leading_zeros(raw_start, raw_actuals)
            active_days_count = sum(1 for x in trimmed_actuals if x > 0)
            prophet_result: Optional[Tuple[float, float]] = None

            if (
                len(trimmed_actuals) >= PRODUCT_PROPHET_MIN_DAYS
                and active_days_count >= PRODUCT_PROPHET_MIN_ACTIVE_DAYS
            ):
                res = run_prophet_daily_forecast(trimmed_start, len(trimmed_actuals), trimmed_actuals)
                # Reject empty future horizons or zero-sum Prophet outputs
                if res is not None and len(res[11]) > 0 and float(res[8]) > 0.0:
                    next_30d = float(res[8])
                    p_daily = max(0.0, next_30d / 30.0)
                    p_conf = (float(res[9]) / 100.0) if not math.isnan(float(res[9])) else 0.5
                    prophet_result = (p_daily, round(max(0.15, min(0.95, p_conf)), 2))

            if prophet_cache is not None:
                prophet_cache[pid] = prophet_result

            if prophet_result is not None:
                prophet_daily, prophet_conf = prophet_result
                use_prophet = True

    if use_prophet:
        # 60/40 blend anchors Prophet to recent velocity without the upward bias of max()
        daily = 0.6 * prophet_daily + 0.4 * daily_velocity
        effective_daily = daily
        conf = prophet_conf
    else:
        effective_daily = daily_velocity * momentum_factor
        active_90d, cv_90d = (stats_90d or {}).get(pid, (0, 1.5))
        conf = _compute_velocity_confidence(daily_velocity, active_90d, cv_90d)

    raw_days = 0.0 if stock <= 0 else (None if effective_daily <= 0 else stock / effective_daily)
    days_out = round(min(raw_days, 365.0), 1) if raw_days is not None else None
    return effective_daily, round(conf, 2), days_out, momentum_factor, use_prophet


def load_inventory_products(cur) -> List[dict]:
    cur.execute(
        """
        SELECT i.product_id, p.sku, p.product_name,
               COALESCE(i.actual, 0)::int AS current_stock,
               COALESCE((
                   SELECT SUM(poi.quantity * COALESCE(poi.conversion_rate, 1))
                   FROM purchase_order_items poi
                   JOIN purchase_orders po ON po.order_id = poi.order_id
                   WHERE poi.product_id = i.product_id
                     AND po.status = 'Pending'
                     AND po.deleted_at IS NULL
                     AND po.purged_at IS NULL
               ), 0)::int AS incoming_stock,
               COALESCE(i.reorder_level, 10)::int AS reorder_level
        FROM inventory i
        JOIN products p ON p.product_id = i.product_id
        WHERE i.status = 'Active'
          AND i.deleted_at IS NULL
          AND i.purged_at IS NULL
          AND p.status = 'Active'
          AND p.is_service = FALSE
          AND p.deleted_at IS NULL
          AND p.purged_at IS NULL
        """
    )
    return cur.fetchall()


def build_product_forecasts(
    cur,
    prophet_cache: Optional[ProphetProductCache] = None,
) -> List[ProductForecastItem]:
    today = today_ph()
    sold14, sold_prev14, sold30, sold365, sold_total, first_dates = load_sold_data(cur)
    stats_90d = load_product_90d_stats(cur, first_dates=first_dates)
    rows = load_inventory_products(cur)
    out: List[ProductForecastItem] = []

    rows_sorted = sorted(rows, key=lambda r: sold30.get(r["product_id"], 0.0), reverse=True)

    for rank, r in enumerate(rows_sorted):
        pid = r["product_id"]
        if sold_total.get(pid, 0.0) <= 0:
            continue

        stock = int(r["current_stock"])
        incoming = int(r.get("incoming_stock") or 0)
        effective_stock = stock + incoming
        rl = int(r["reorder_level"])
        q14 = sold14.get(pid, 0.0)

        effective_daily, conf, days_out, momentum_factor, _use_prophet = compute_product_demand(
            cur=cur,
            pid=pid,
            stock=stock,
            q14=q14,
            q_prev14=sold_prev14.get(pid, 0.0),
            q30=sold30.get(pid, 0.0),
            q365=sold365.get(pid, 0.0),
            sold_total=sold_total.get(pid, 0.0),
            first_sale=first_dates.get(pid),
            rank=rank,
            prophet_cache=prophet_cache,
            stats_90d=stats_90d,
        )

        demand_14d = max(q14 * momentum_factor, effective_daily * 14.0)
        reorder_by = None
        if effective_stock < demand_14d and effective_daily > 0:
            reorder_by = (today + timedelta(days=max(1, int(7 - conf * 5)))).isoformat()

        out.append(
            ProductForecastItem(
                product_id=pid,
                sku=r["sku"] or "",
                product_name=r["product_name"] or "",
                current_stock=stock,
                predicted_demand_30d=round(effective_daily * 30, 1),
                reorder_by=reorder_by,
                confidence=round(conf, 2),
                days_to_stockout=days_out,
                reorder_level=rl,
            )
        )

    out.sort(key=lambda x: x.predicted_demand_30d, reverse=True)
    return out


def assemble_sales_forecast(
    cur,
    days: int,
    prophet_cache: Optional[ProphetProductCache] = None,
) -> SalesForecastResponse:
    view_days = max(7, min(days, 365))
    train_days = 730

    start, actuals = load_daily_revenue(cur, train_days)
    actual_len = len(actuals)

    series, engine, next_fc, _in_sample_acc, trend = build_sales_series(start, actual_len, actuals)

    # Real out-of-sample WAPE accuracy via 30-day holdout backtest (None when < 90 days)
    bt_accuracy = backtest_accuracy(actuals, holdout=BACKTEST_HOLDOUT_DAYS, start=start)

    historical_points = series[:actual_len]
    future_points_list = series[actual_len:]

    view_history = historical_points[-view_days:] if view_days < actual_len else historical_points
    final_series = view_history + future_points_list

    products = build_product_forecasts(cur, prophet_cache=prophet_cache)
    return SalesForecastResponse(
        next_period_forecast=next_fc,
        forecast_accuracy=bt_accuracy,
        trend_direction=trend,
        series=final_series,
        product_forecasts=products,
        model_status=None,
        served_from_cache=False,
        forecast_engine=engine,
    )


def _urgency(days: Optional[float], stock: int, demand_14d: float) -> str:
    if stock <= 0:
        return "High"
    if days is not None and days < 7:
        return "High"
    if days is not None and days < 14:
        return "Medium"
    if demand_14d > stock:
        return "Medium"
    return "Low"


def _resolve_urgency(
    inv_status: str, days_out: Optional[float], stock: int, demand_14d: float
) -> Literal["High", "Medium", "Low"]:
    base_u = _urgency(days_out, stock, demand_14d)
    if inv_status == "Out of Stock":
        return "High"
    if inv_status == "Low" and base_u == "Low":
        return "Medium"
    return cast(Literal["High", "Medium", "Low"], base_u)


def assemble_stock_prediction(
    cur,
    prophet_cache: Optional[ProphetProductCache] = None,
) -> StockPredictionResponse:
    sold14, sold_prev14, sold30, sold365, sold_total, first_dates = load_sold_data(cur)
    stats_90d = load_product_90d_stats(cur, first_dates=first_dates)
    cur.execute(
        """
        SELECT i.product_id, p.sku, p.product_name,
               COALESCE(i.actual, 0)::int AS current_stock,
               COALESCE((
                   SELECT SUM(poi.quantity * COALESCE(poi.conversion_rate, 1))
                   FROM purchase_order_items poi
                   JOIN purchase_orders po ON po.order_id = poi.order_id
                   WHERE poi.product_id = i.product_id
                     AND po.status = 'Pending'
                     AND po.deleted_at IS NULL
                     AND po.purged_at IS NULL
               ), 0)::int AS incoming_stock,
               COALESCE(i.reorder_level, 10)::int AS reorder_level,
               CASE
                 WHEN COALESCE(i.actual, 0) <= 0 THEN 'Out of Stock'
                 WHEN COALESCE(i.actual, 0) <= COALESCE(i.reorder_level, 10) THEN 'Low'
                 ELSE 'Normal'
               END AS inventory_status,
               p.supplier_id,
               sup.supplier_name,
               CAST(p.unit_price AS FLOAT) AS unit_price
        FROM inventory i
        JOIN products p ON p.product_id = i.product_id
        LEFT JOIN suppliers sup ON sup.supplier_id = p.supplier_id
        WHERE i.status = 'Active'
          AND i.deleted_at IS NULL
          AND i.purged_at IS NULL
          AND p.status = 'Active'
          AND p.is_service = FALSE
          AND p.deleted_at IS NULL
          AND p.purged_at IS NULL
        """
    )
    rows = cur.fetchall()

    risk_analysis: List[StockRiskAnalysisPoint] = []
    horizon: List[StockHorizonPrediction] = []
    critical: List[CriticalStockItem] = []
    high = med = low = 0
    days_list: List[float] = []

    rows_sorted = sorted(rows, key=lambda r: sold30.get(r["product_id"], 0.0), reverse=True)

    for rank, r in enumerate(rows_sorted):
        pid = r["product_id"]
        if sold_total.get(pid, 0.0) <= 0:
            continue

        name = r["product_name"] or ""
        stock = int(r["current_stock"])
        incoming = int(r.get("incoming_stock") or 0)
        effective_stock = stock + incoming
        q14_raw = sold14.get(pid, 0.0)
        rl = int(r["reorder_level"])
        inv_status = r["inventory_status"]

        effective_daily, conf, days_out, momentum_factor, _use_prophet = compute_product_demand(
            cur=cur,
            pid=pid,
            stock=stock,
            q14=q14_raw,
            q_prev14=sold_prev14.get(pid, 0.0),
            q30=sold30.get(pid, 0.0),
            q365=sold365.get(pid, 0.0),
            sold_total=sold_total.get(pid, 0.0),
            first_sale=first_dates.get(pid),
            rank=rank,
            prophet_cache=prophet_cache,
            stats_90d=stats_90d,
        )

        if days_out is not None:
            days_list.append(days_out)

        risk_analysis.append(
            StockRiskAnalysisPoint(
                product_name=name,
                days_to_stockout=days_out,
                predicted_demand_30d=round(effective_daily * 30, 1),
                current_stock=stock,
                confidence=round(conf, 2),
            )
        )

        # demand_14d with momentum floor is used for target stock, reorder qty, and critical checks
        demand_14d = max(q14_raw * momentum_factor, effective_daily * 14.0)
        safety_buffer = max(float(rl), effective_daily * 3.0)
        target_stock_2w = demand_14d + safety_buffer

        # Consistent effective_daily basis across all three stock projection horizons
        d7 = effective_daily * 7.0
        d14 = effective_daily * 14.0
        d30 = effective_daily * 30.0

        u = _resolve_urgency(inv_status, days_out, stock, demand_14d)
        if u == "High":
            high += 1
        elif u == "Medium":
            med += 1
        else:
            low += 1

        s7 = round(max(0.0, float(stock) - d7), 1)
        s14 = round(max(0.0, float(stock) - d14), 1)
        s30 = round(max(0.0, float(stock) - d30), 1)

        is_out = inv_status == "Out of Stock"
        if is_out:
            rec = max(
                int(math.ceil(target_stock_2w)),
                int(math.ceil(q14_raw * 1.15)),
                int(rl * 2),
            )
            rec = max(0, rec - incoming)
        else:
            if effective_stock < target_stock_2w:
                rec = int(math.ceil(target_stock_2w - effective_stock))
                if q14_raw >= 5 and stock <= rl:
                    rec = max(rec, int(math.ceil(q14_raw * momentum_factor)) - incoming)
                    rec = max(0, rec)
            else:
                rec = 0

        horizon.append(
            StockHorizonPrediction(
                product_id=pid,
                sku=r["sku"] or "",
                product_name=name,
                supplier_id=r["supplier_id"],
                supplier_name=r["supplier_name"] or "Unassigned",
                current_stock=stock,
                incoming_stock=incoming,
                stock_7d=s7,
                stock_14d=s14,
                stock_30d=s30,
                recommended_order=rec,
                urgency=u,
                unit_price=float(r["unit_price"] or 0.0),
                reorder_level=rl,
            )
        )

        if is_out or u == "High" or (days_out is not None and days_out < 14 and effective_daily > 0):
            critical.append(
                CriticalStockItem(
                    product_id=pid,
                    product_name=name,
                    days_to_stockout=days_out or 0.0,
                    recommended_order=max(rec, int(rl * 1.5), int(math.ceil(demand_14d))),
                )
            )

    total_active_stock = sum(
        p.current_stock for p in risk_analysis if p.days_to_stockout is not None and p.predicted_demand_30d > 0
    )
    total_active_daily = sum(
        p.predicted_demand_30d / 30.0 for p in risk_analysis if p.days_to_stockout is not None and p.predicted_demand_30d > 0
    )

    if total_active_daily > 0 and total_active_stock > 0:
        avg_days: Optional[float] = total_active_stock / total_active_daily
    else:
        realistic_days = [min(d, 120.0) for d in days_list if d is not None]
        avg_days = sum(realistic_days) / len(realistic_days) if realistic_days else None

    return StockPredictionResponse(
        risk_stats=StockRiskStats(
            high_risk=high,
            medium_risk=med,
            low_risk=low,
            avg_days_to_stockout=round(avg_days, 1) if avg_days is not None else None,
        ),
        risk_analysis=risk_analysis,
        horizon_predictions=horizon,
        critical_items=critical,
        model_status=None,
        served_from_cache=False,
        forecast_engine="hybrid_prophet_velocity_14d",
    )

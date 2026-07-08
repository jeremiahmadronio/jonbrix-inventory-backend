"""Automated pytest suite verifying Jonbrix forecasting & stock prediction fixes."""

from __future__ import annotations

from datetime import date, timedelta
from typing import Any, List, Tuple
from unittest.mock import patch

import numpy as np
import pytest

from services.analytics_engine import (
    ProphetProductCache,
    _clean_gaps,
    _rolling_mean_series,
    _trim_leading_zeros,
    assemble_stock_prediction,
    backtest_accuracy,
    build_sales_series,
    compute_product_demand,
    load_daily_revenue,
    load_product_90d_stats,
    load_sold_data,
    today_ph,
)
from services.prophet_timeseries import smooth_series


class _FakeCursor:
    """Minimal cursor stub returning canned query results and recording SQL params."""

    def __init__(self, responses: List[List[dict]]):
        self._responses = list(responses)
        self.calls: List[Tuple[str, Any]] = []

    def execute(self, sql: str, params: Any = None) -> None:
        self.calls.append((sql, params))

    def fetchall(self) -> List[dict]:
        return self._responses.pop(0) if self._responses else []


def test_smooth_series_constant_no_edge_drop():
    series = np.array([100.0] * 12)
    smoothed = smooth_series(series, window=3)
    assert len(smoothed) == len(series)
    assert smoothed[0] == pytest.approx(100.0)
    assert smoothed[-1] == pytest.approx(100.0)
    assert np.allclose(smoothed, 100.0)


def test_bound_invariant_prophet_and_rolling_mean():
    today = today_ph()
    start_short = today - timedelta(days=15)
    short_actuals = [100.0, 0.0, 250.0, 50.0, 0.0] * 3
    rm_series, _, _, _ = _rolling_mean_series(start_short, len(short_actuals), short_actuals)
    assert len(rm_series) == len(short_actuals) + 30
    for pt in rm_series:
        assert 0.0 <= pt.lower_bound <= pt.forecast_sales <= pt.upper_bound

    start_long = today - timedelta(days=60)
    long_actuals = [
        800.0 + i * 15.0 + (200.0 if i % 7 in (5, 6) else 0.0)
        for i in range(60)
    ]
    series, engine, _, _, _ = build_sales_series(start_long, len(long_actuals), long_actuals)
    assert engine == "prophet"
    assert len(series) == 60 + 30
    assert series[60].date == today.isoformat()
    for pt in series:
        assert 0.0 <= pt.lower_bound <= pt.forecast_sales <= pt.upper_bound


def test_new_product_10_days_active_and_momentum_one():
    today = today_ph()
    first_sale = today - timedelta(days=10)
    cur = _FakeCursor([[], []])
    effective_daily, conf, days_out, momentum, use_prophet = compute_product_demand(
        cur=cur,
        pid=105,
        stock=30,
        q14=20.0,
        q_prev14=0.0,
        q30=20.0,
        q365=20.0,
        sold_total=20.0,
        first_sale=first_sale,
        rank=10,
        stats_90d={105: (10, 0.2)},
    )
    assert use_prophet is False
    # days_active = (today - first_sale).days = 10 -> daily_14 = 20 / 10 = 2.0, momentum = 1.00
    assert momentum == pytest.approx(1.0)
    assert effective_daily == pytest.approx(2.0)
    assert days_out == pytest.approx(15.0)
    assert conf <= 0.85


def test_new_product_20_days_uses_velocity_not_prophet():
    today = today_ph()
    first_sale = today - timedelta(days=20)
    sales_rows = [{"d": today - timedelta(days=i), "qty": 2.0} for i in range(1, 21)]
    cur = _FakeCursor([sales_rows, []])
    effective_daily, conf, days_out, momentum, use_prophet = compute_product_demand(
        cur=cur,
        pid=101,
        stock=20,
        q14=28.0,
        q_prev14=12.0,
        q30=40.0,
        q365=40.0,
        sold_total=40.0,
        first_sale=first_sale,
        rank=0,
        prophet_cache={},
        stats_90d={101: (20, 0.1)},
    )
    assert use_prophet is False
    assert effective_daily > 0
    assert conf <= 0.85
    assert days_out is not None and days_out > 0


def test_trim_leading_zeros_45_days_not_730():
    today = today_ph()
    base_start = today - timedelta(days=730)
    raw = [0.0] * (730 - 45) + [3.0] * 45
    trimmed_start, trimmed = _trim_leading_zeros(base_start, raw)
    assert len(trimmed) == 45
    assert trimmed_start == today - timedelta(days=45)

    _, empty = _trim_leading_zeros(base_start, [0.0] * 30)
    assert empty == []


def test_out_of_stock_product_high_urgency_and_recommended_order():
    today = today_ph()
    first_sale = today - timedelta(days=40)
    sold_rows = [
        {
            "product_id": 1,
            "qty_14d": 14.0,
            "qty_prev_14d": 14.0,
            "qty_30d": 30.0,
            "qty_365d": 40.0,
            "qty_total": 40.0,
            "first_sale": first_sale,
        }
    ]
    return_rows: List[dict] = []
    stats_rows = [
        {
            "product_id": 1,
            "active_days": 20,
            "sum_qty": 40.0,
            "sum_sq_qty": 80.0,
            "first_in_window": first_sale,
        }
    ]
    inv_rows = [
        {
            "product_id": 1,
            "sku": "BRK-001",
            "product_name": "Brake Pad Front",
            "current_stock": 0,
            "incoming_stock": 0,
            "reorder_level": 10,
            "inventory_status": "Out of Stock",
            "supplier_id": 1,
            "supplier_name": "Main Supplier",
            "unit_price": 250.0,
        }
    ]
    daily_rows = [{"d": today - timedelta(days=i), "qty": 1.0} for i in range(1, 41)]
    cur = _FakeCursor([sold_rows, return_rows, stats_rows, inv_rows, daily_rows, []])

    resp = assemble_stock_prediction(cur)
    assert len(resp.horizon_predictions) == 1
    item = resp.horizon_predictions[0]
    assert item.urgency == "High"
    assert item.recommended_order > 0
    assert resp.risk_analysis[0].days_to_stockout == 0.0
    assert resp.risk_stats.high_risk == 1


def test_product_with_sales_gap_no_crash_sensible_demand():
    today = today_ph()
    first_sale = today - timedelta(days=60)
    cur = _FakeCursor([[], []])
    effective_daily, conf, days_out, _mom, use_prophet = compute_product_demand(
        cur=cur,
        pid=202,
        stock=15,
        q14=0.0,
        q_prev14=10.0,
        q30=10.0,
        q365=25.0,
        sold_total=25.0,
        first_sale=first_sale,
        rank=10,
        stats_90d={202: (10, 0.8)},
    )
    assert use_prophet is False
    assert effective_daily > 0
    assert 0.15 <= conf <= 0.85
    assert days_out is not None and days_out > 0


def test_low_stock_3_days_left_stays_high_and_projections_consistent():
    today = today_ph()
    first_sale = today - timedelta(days=50)
    sold_rows = [
        {
            "product_id": 2,
            "qty_14d": 28.0,
            "qty_prev_14d": 28.0,
            "qty_30d": 60.0,
            "qty_365d": 100.0,
            "qty_total": 100.0,
            "first_sale": first_sale,
        }
    ]
    stats_rows = [
        {
            "product_id": 2,
            "active_days": 30,
            "sum_qty": 60.0,
            "sum_sq_qty": 130.0,
            "first_in_window": first_sale,
        }
    ]
    inv_rows = [
        {
            "product_id": 2,
            "sku": "OIL-001",
            "product_name": "Engine Oil 10W-40",
            "current_stock": 6,
            "incoming_stock": 0,
            "reorder_level": 10,
            "inventory_status": "Low",
            "supplier_id": 1,
            "supplier_name": "Main Supplier",
            "unit_price": 320.0,
        }
    ]
    daily_rows = [{"d": today - timedelta(days=i), "qty": 2.0} for i in range(1, 51)]
    cur = _FakeCursor([sold_rows, [], stats_rows, inv_rows, daily_rows, []])

    resp = assemble_stock_prediction(cur)
    assert len(resp.horizon_predictions) == 1
    item = resp.horizon_predictions[0]
    assert item.urgency == "High"
    assert item.stock_7d <= item.current_stock
    assert item.stock_14d <= item.stock_7d
    assert item.stock_30d <= item.stock_14d

    # Check exact effective_daily consistency on high-stock item (no zero clamping)
    inv_rows_high = [dict(inv_rows[0], current_stock=100, inventory_status="Normal")]
    cur2 = _FakeCursor([sold_rows, [], stats_rows, inv_rows_high, daily_rows, []])
    resp2 = assemble_stock_prediction(cur2)
    h = resp2.horizon_predictions[0]
    eff_daily = resp2.risk_analysis[0].predicted_demand_30d / 30.0
    assert h.stock_7d == pytest.approx(round(100.0 - eff_daily * 7.0, 1), abs=0.2)
    assert h.stock_14d == pytest.approx(round(100.0 - eff_daily * 14.0, 1), abs=0.2)
    assert h.stock_30d == pytest.approx(round(100.0 - eff_daily * 30.0, 1), abs=0.2)


def test_reject_empty_or_zero_prophet_output_falls_back_to_velocity():
    today = today_ph()
    first_sale = today - timedelta(days=90)
    daily_rows = [{"d": today - timedelta(days=i), "qty": 3.0} for i in range(1, 91)]

    # Case A: empty future array
    empty_future_tuple = (
        np.ones(90), np.ones(90), np.ones(90),
        np.ones(90), np.zeros(90), np.zeros(90), np.zeros(90), np.zeros(90),
        90.0, 90.0, "flat",
        np.zeros(0), np.zeros(0), np.zeros(0),
        np.zeros(0), np.zeros(0), np.zeros(0), np.zeros(0), np.zeros(0),
        np.ones(90),
    )
    cache_a: ProphetProductCache = {}
    with patch("services.analytics_engine.run_prophet_daily_forecast", return_value=empty_future_tuple):
        cur = _FakeCursor([daily_rows, []])
        _eff, _conf, _days, _mom, use_prophet = compute_product_demand(
            cur, 50, 40, 42.0, 40.0, 90.0, 270.0, 270.0, first_sale, rank=0, prophet_cache=cache_a
        )
        assert use_prophet is False
        assert cache_a[50] is None

    # Case B: zero future sum
    zero_sum_tuple = (
        np.ones(90), np.ones(90), np.ones(90),
        np.ones(90), np.zeros(90), np.zeros(90), np.zeros(90), np.zeros(90),
        0.0, 90.0, "flat",
        np.zeros(30), np.zeros(30), np.zeros(30),
        np.zeros(30), np.zeros(30), np.zeros(30), np.zeros(30), np.zeros(30),
        np.ones(90),
    )
    cache_b: ProphetProductCache = {}
    with patch("services.analytics_engine.run_prophet_daily_forecast", return_value=zero_sum_tuple):
        cur = _FakeCursor([daily_rows, []])
        _eff, _conf, _days, _mom, use_prophet = compute_product_demand(
            cur, 51, 40, 42.0, 40.0, 90.0, 270.0, 270.0, first_sale, rank=0, prophet_cache=cache_b
        )
        assert use_prophet is False
        assert cache_b[51] is None


def test_build_sales_series_falls_back_when_prophet_future_empty():
    today = today_ph()
    start = today - timedelta(days=45)
    actuals = [500.0 + i * 10.0 for i in range(45)]
    empty_future_tuple = (
        np.ones(45) * 500, np.ones(45) * 400, np.ones(45) * 600,
        np.ones(45) * 500, np.zeros(45), np.zeros(45), np.zeros(45), np.zeros(45),
        0.0, 90.0, "flat",
        np.zeros(0), np.zeros(0), np.zeros(0),
        np.zeros(0), np.zeros(0), np.zeros(0), np.zeros(0), np.zeros(0),
        np.ones(45) * 500,
    )
    with patch("services.analytics_engine.run_prophet_daily_forecast", return_value=empty_future_tuple):
        series, engine, _nxt, _acc, _tr = build_sales_series(start, len(actuals), actuals)
        assert engine == "rolling_mean"
        future_pts = [p for p in series if p.event_icon == "ai_predicted"]
        assert len(future_pts) == 30
        assert future_pts[0].date == today.isoformat()


def test_today_ph_passed_as_sql_params(monkeypatch):
    fake_today = date(2026, 7, 15)
    monkeypatch.setattr("services.analytics_engine.today_ph", lambda: fake_today)

    cur = _FakeCursor([[], []])
    start, actuals = load_daily_revenue(cur, 30)
    assert start == fake_today - timedelta(days=1)
    assert actuals == [0.0]
    assert len(cur.calls) == 2
    for sql, params in cur.calls:
        assert "CURRENT_DATE" not in sql
        assert fake_today in params


def test_load_sold_data_nets_out_approved_return_in_14d():
    today = today_ph()
    first_sale = today - timedelta(days=30)
    sales_rows = [
        {
            "product_id": 7,
            "qty_14d": 20.0,
            "qty_prev_14d": 10.0,
            "qty_30d": 30.0,
            "qty_365d": 30.0,
            "qty_total": 30.0,
            "first_sale": first_sale,
        }
    ]
    return_rows = [
        {
            "product_id": 7,
            "ret_14d": 5.0,
            "ret_prev_14d": 0.0,
            "ret_30d": 5.0,
            "ret_365d": 5.0,
            "ret_total": 5.0,
        }
    ]
    cur = _FakeCursor([sales_rows, return_rows])
    q14, q_prev14, q30, q365, q_total, first_dates = load_sold_data(cur)
    assert q14[7] == pytest.approx(15.0)
    assert q_prev14[7] == pytest.approx(10.0)
    assert q30[7] == pytest.approx(25.0)
    assert q365[7] == pytest.approx(25.0)
    assert q_total[7] == pytest.approx(25.0)
    assert first_dates[7] == first_sale


def test_clean_gaps_shared_between_chart_and_backtest():
    raw = [100.0, 0.0, 120.0, 0.0, 0.0, 140.0]
    cleaned = _clean_gaps(raw)
    assert cleaned[0] == 100.0
    assert cleaned[1] is None  # isolated zero between sales -> gap
    assert cleaned[2] == 120.0
    assert cleaned[3] is None  # adjacent to 120.0 -> gap
    assert cleaned[4] is None  # adjacent to 140.0 -> gap
    assert cleaned[5] == 140.0

    # Verify backtest passes NaN for cleaned gaps into run_prophet_daily_forecast
    series_95 = [100.0] * 95
    series_95[10] = 0.0  # isolated gap in training portion
    captured: List[List[float]] = []

    def _spy(start, days, actuals, forecast_periods=30):
        captured.append(list(actuals))
        return None

    with patch("services.analytics_engine.run_prophet_daily_forecast", side_effect=_spy):
        backtest_accuracy(series_95, holdout=30)
    assert len(captured) == 1
    assert np.isnan(captured[0][10])


def test_cv_with_zero_days_higher_for_intermittent_than_steady():
    today = today_ph()
    first_sale = today - timedelta(days=90)
    # Product A (steady): 90 active days, 2 units every day -> sum=180, sum_sq=360 -> CV = 0.0
    # Product B (intermittent): 10 active days, 18 units on each active day -> sum=180, sum_sq=3240 -> high CV
    rows = [
        {
            "product_id": 1,
            "active_days": 90,
            "sum_qty": 180.0,
            "sum_sq_qty": 360.0,
            "first_in_window": first_sale,
        },
        {
            "product_id": 2,
            "active_days": 10,
            "sum_qty": 180.0,
            "sum_sq_qty": 3240.0,
            "first_in_window": first_sale,
        },
    ]
    cur = _FakeCursor([rows])
    stats = load_product_90d_stats(cur, first_dates={1: first_sale, 2: first_sale})
    active_steady, cv_steady = stats[1]
    active_inter, cv_inter = stats[2]
    assert active_steady == 90
    assert active_inter == 10
    assert cv_steady == pytest.approx(0.0, abs=1e-6)
    assert cv_inter > cv_steady
    assert cv_inter > 2.0


def test_backtest_accuracy_short_and_long_series():
    assert backtest_accuracy([1000.0] * 89) is None

    series_120 = [
        1200.0 + i * 10.0 + (250.0 if i % 7 in (5, 6) else 0.0)
        for i in range(120)
    ]
    acc = backtest_accuracy(series_120, holdout=30)
    assert acc is not None
    assert 0.0 <= acc <= 100.0


def test_prophet_cache_prevents_double_fit():
    today = today_ph()
    first_sale = today - timedelta(days=90)
    daily_rows = [{"d": today - timedelta(days=i), "qty": 5.0 + (i % 3)} for i in range(1, 91)]
    cache: ProphetProductCache = {}

    with patch("services.analytics_engine.run_prophet_daily_forecast") as mock_prophet:
        mock_prophet.return_value = (
            np.ones(90), np.ones(90), np.ones(90),
            np.ones(90), np.zeros(90), np.zeros(90), np.zeros(90), np.zeros(90),
            150.0, 90.0, "flat",
            np.ones(30), np.ones(30), np.ones(30),
            np.ones(30), np.zeros(30), np.zeros(30), np.zeros(30), np.zeros(30),
            np.ones(90),
        )
        cur1 = _FakeCursor([daily_rows, []])
        res1 = compute_product_demand(
            cur1, 99, 50, 70.0, 65.0, 150.0, 450.0, 450.0, first_sale, rank=0, prophet_cache=cache
        )
        cur2 = _FakeCursor([daily_rows, []])
        res2 = compute_product_demand(
            cur2, 99, 50, 70.0, 65.0, 150.0, 450.0, 450.0, first_sale, rank=0, prophet_cache=cache
        )

        assert mock_prophet.call_count == 1
        assert res1[4] is True and res2[4] is True
        assert res1[0] == res2[0]

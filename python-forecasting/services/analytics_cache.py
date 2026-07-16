"""Cache and training-run persistence for Jonbrix analytics_model_cache & analytics_model_runs."""

from __future__ import annotations

import json
import logging
import threading
import time
from datetime import datetime, timedelta, timezone
from typing import Optional, Tuple

import psycopg2.extras

from database import get_connection
from models import (
    AnalyticsModelStatus,
    AnalyticsModelStatusGroupResponse,
    SalesForecastResponse,
    StockPredictionResponse,
)
from services.analytics_engine import (
    ProphetProductCache,
    assemble_sales_forecast,
    assemble_stock_prediction,
)

log = logging.getLogger("jonbrix.forecasting.cache")

MODEL_KEYS = ("forecast_30d", "stock_prediction")
CACHE_TTL_HOURS = 6
_refresh_lock = threading.Lock()


def _iso(dt: Optional[datetime]) -> Optional[str]:
    if dt is None:
        return None
    if isinstance(dt, datetime):
        return dt.isoformat()
    return str(dt)


def ensure_cache_rows(cur) -> None:
    for key in MODEL_KEYS:
        cur.execute(
            """
            INSERT INTO analytics_model_cache (model_key, payload)
            VALUES (%s, '{}'::jsonb)
            ON CONFLICT (model_key) DO NOTHING
            """,
            (key,),
        )


def fetch_model_status(cur, model_key: str) -> AnalyticsModelStatus:
    ensure_cache_rows(cur)
    cur.execute(
        """
        SELECT model_key, status, model_engine, message,
               last_trained_at, next_scheduled_run, training_duration_ms
        FROM v_analytics_model_status
        WHERE model_key = %s
        """,
        (model_key,),
    )
    row = cur.fetchone()
    if not row:
        return AnalyticsModelStatus(
            model_key=model_key,
            status="not_trained",
            engine="prophet",
            message="",
        )
    return AnalyticsModelStatus(
        model_key=row["model_key"],
        status=row.get("status") or "not_trained",
        engine=row.get("model_engine") or "prophet",
        message=row.get("message") or "",
        last_trained_at=_iso(row.get("last_trained_at")),
        next_scheduled_run=_iso(row.get("next_scheduled_run")),
        training_duration_ms=row.get("training_duration_ms"),
    )


def fetch_status_group(cur) -> AnalyticsModelStatusGroupResponse:
    return AnalyticsModelStatusGroupResponse(
        forecast_30d=fetch_model_status(cur, "forecast_30d"),
        stock_prediction=fetch_model_status(cur, "stock_prediction"),
    )


def _save_model_result(cur, model_key: str, engine: str, payload_dict: dict, duration_ms: int, message: str) -> None:
    ensure_cache_rows(cur)
    next_run = datetime.now(timezone.utc) + timedelta(hours=CACHE_TTL_HOURS)
    cur.execute(
        """
        UPDATE analytics_model_cache
        SET payload = %s::jsonb,
            next_scheduled_run = %s
        WHERE model_key = %s
        """,
        (json.dumps(payload_dict), next_run, model_key),
    )
    cur.execute(
        """
        INSERT INTO analytics_model_runs (
            model_key, model_engine, status, message, started_at, finished_at, duration_ms
        )
        VALUES (%s, %s, 'ready', %s, NOW() - (%s * INTERVAL '1 millisecond'), NOW(), %s)
        """,
        (model_key, engine, message, duration_ms, duration_ms),
    )


def slice_sales_forecast(resp: SalesForecastResponse, days: int) -> SalesForecastResponse:
    """Trim the historical portion of a forecast to `days`, keeping the future horizon."""
    hist = [p for p in resp.series if p.event_icon != "ai_predicted"]
    fut = [p for p in resp.series if p.event_icon == "ai_predicted"]
    view_hist = hist[-days:] if days < len(hist) else hist
    return resp.model_copy(update={"series": view_hist + fut})


def load_cached_sales_forecast(cur, days: int) -> Optional[SalesForecastResponse]:
    cur.execute(
        """
        SELECT payload, status
        FROM v_analytics_model_status
        WHERE model_key = 'forecast_30d'
        """
    )
    row = cur.fetchone()
    if not row or row.get("status") != "ready":
        return None
    payload = row.get("payload")
    if not isinstance(payload, dict) or not payload.get("series"):
        return None

    return slice_sales_forecast(SalesForecastResponse.model_validate(payload), days).model_copy(
        update={
            "served_from_cache": True,
            "model_status": fetch_model_status(cur, "forecast_30d"),
        }
    )


def load_cached_stock_prediction(cur) -> Optional[StockPredictionResponse]:
    cur.execute(
        """
        SELECT payload, status
        FROM v_analytics_model_status
        WHERE model_key = 'stock_prediction'
        """
    )
    row = cur.fetchone()
    if not row or row.get("status") != "ready":
        return None
    payload = row.get("payload")
    if not isinstance(payload, dict) or "risk_stats" not in payload:
        return None

    resp = StockPredictionResponse.model_validate(payload)
    return resp.model_copy(
        update={
            "served_from_cache": True,
            "model_status": fetch_model_status(cur, "stock_prediction"),
        }
    )


def run_retrain_all() -> Tuple[bool, str]:
    if not _refresh_lock.acquire(blocking=False):
        return False, "Model retraining is already in progress."

    try:
        conn = get_connection()
        try:
            with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
                ensure_cache_rows(cur)

                # Shared per-run Prophet cache avoids fitting top 5 products twice
                prophet_cache: ProphetProductCache = {}

                # 1. Sales Forecast (365-day view trained on up to 730 days)
                t0 = time.perf_counter()
                sales_resp = assemble_sales_forecast(cur, 365, prophet_cache=prophet_cache)
                sales_ms = int((time.perf_counter() - t0) * 1000)
                _save_model_result(
                    cur,
                    "forecast_30d",
                    sales_resp.forecast_engine,
                    sales_resp.model_dump(exclude={"model_status"}),
                    sales_ms,
                    f"Trained with {sales_resp.forecast_engine} ({len(sales_resp.series)} points)",
                )

                # 2. Stock Prediction (reuses per-product Prophet results from prophet_cache)
                t1 = time.perf_counter()
                stock_resp = assemble_stock_prediction(cur, prophet_cache=prophet_cache)
                stock_ms = int((time.perf_counter() - t1) * 1000)
                _save_model_result(
                    cur,
                    "stock_prediction",
                    stock_resp.forecast_engine,
                    stock_resp.model_dump(exclude={"model_status"}),
                    stock_ms,
                    f"Evaluated {len(stock_resp.horizon_predictions)} active products",
                )

                conn.commit()
                return True, f"Models retrained successfully ({sales_ms + stock_ms} ms)."
        finally:
            conn.close()
    except Exception as e:
        log.exception("Forecast model retrain failed: %s", e)
        return False, f"Retrain failed: {e}"
    finally:
        _refresh_lock.release()


def mark_cache_stale() -> None:
    conn = get_connection()
    try:
        with conn.cursor() as cur:
            ensure_cache_rows(cur)
            for key in MODEL_KEYS:
                cur.execute(
                    """
                    INSERT INTO analytics_model_runs (model_key, model_engine, status, message, started_at, finished_at, duration_ms)
                    VALUES (%s, 'prophet', 'stale', 'Cache invalidated manually', NOW(), NOW(), 0)
                    """,
                    (key,),
                )
            conn.commit()
    finally:
        conn.close()

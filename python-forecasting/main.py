"""FastAPI microservice for Jonbrix Prophet Sales Forecasting & Stock Prediction."""

from __future__ import annotations

import logging
import os
import threading
import time

import psycopg2.extras
from fastapi import FastAPI, Query
from fastapi.middleware.cors import CORSMiddleware

from database import get_connection, verify_database_connection
from models import (
    AnalyticsModelStatusGroupResponse,
    AnalyticsRetrainResponse,
    SalesForecastResponse,
    StockPredictionResponse,
)
from services.analytics_cache import (
    _save_model_result,
    ensure_cache_rows,
    fetch_model_status,
    fetch_status_group,
    load_cached_sales_forecast,
    load_cached_stock_prediction,
    mark_cache_stale,
    run_retrain_all,
    slice_sales_forecast,
)
from services.analytics_engine import assemble_sales_forecast, assemble_stock_prediction

logging.basicConfig(
    level=logging.INFO,
    format="%(levelname)s %(name)s: %(message)s",
)
log = logging.getLogger("jonbrix.forecasting.main")

app = FastAPI(
    title="Jonbrix Prophet Forecasting Service",
    version="1.0.0",
)

allowed_origins_env = os.getenv("CORS_ALLOWED_ORIGINS", "http://localhost:5173")
allowed_origins = [o.strip() for o in allowed_origins_env.split(",") if o.strip()]

app.add_middleware(
    CORSMiddleware,
    allow_origins=allowed_origins,
    allow_origin_regex=r"https?://(localhost|127\.0\.0\.1)(:\d+)?",
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


def _prewarm_cache() -> None:
    """Rebuild the analytics cache in the background so GETs are served instantly."""
    try:
        ok, msg = run_retrain_all()
        if ok:
            log.info("Startup pre-warm complete: %s", msg)
        else:
            log.warning("Startup pre-warm skipped: %s", msg)
    except Exception as e:
        log.warning("Startup pre-warm failed: %s", e)


@app.on_event("startup")
def on_startup():
    """Verify PostgreSQL connectivity and trigger background cache warm-up."""
    try:
        verify_database_connection()
    except Exception as e:
        log.warning("Database check at startup failed: %s", e)
    # Warm the cache without blocking server startup.
    threading.Thread(target=_prewarm_cache, name="forecast-prewarm", daemon=True).start()


@app.get("/health")
def health():
    """Return a lightweight liveness check for the Spring Boot proxy manager.

    Returns:
        dict: Service status indicator and identifier.
    """
    return {"status": "ok", "service": "jonbrix-python-forecasting"}


@app.get("/api/forecasting/sales", response_model=SalesForecastResponse)
def get_sales_forecast(
    days: int = Query(90, ge=7, le=365),
    use_cache: bool = Query(True),
) -> SalesForecastResponse:
    """Return historical daily revenue plus a 30-day Prophet forecast.

    Args:
        days: Number of historical days to include in the response window (7–365).
        use_cache: When ``True``, serve the cached 365-day forecast sliced to ``days``.

    Returns:
        SalesForecastResponse: Revenue forecast series, accuracy, and product demand.
    """
    conn = get_connection()
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            ensure_cache_rows(cur)
            if use_cache:
                cached = load_cached_sales_forecast(cur, days)
                if cached is not None:
                    return cached
            # Assemble the full 365-day horizon so the stored payload matches the
            # retrain format and can be sliced per range (30D/90D/180D/1Y) later.
            t0 = time.perf_counter()
            full_resp = assemble_sales_forecast(cur, 365)
            duration_ms = int((time.perf_counter() - t0) * 1000)
            # Write-through: persist so repeat requests within the TTL return instantly.
            _save_model_result(
                cur,
                "forecast_30d",
                full_resp.forecast_engine,
                full_resp.model_dump(exclude={"model_status"}),
                duration_ms,
                f"Computed on demand with {full_resp.forecast_engine} "
                f"({len(full_resp.series)} points)",
            )
            conn.commit()
            return slice_sales_forecast(full_resp, days).model_copy(
                update={"model_status": fetch_model_status(cur, "forecast_30d")}
            )
    finally:
        conn.close()


@app.get("/api/forecasting/stock-prediction", response_model=StockPredictionResponse)
def get_stock_prediction(use_cache: bool = Query(True)) -> StockPredictionResponse:
    """Return hybrid Prophet + velocity stockout risk predictions for active products.

    Args:
        use_cache: When ``True``, return the cached prediction payload if ready.

    Returns:
        StockPredictionResponse: Risk counts, horizon projections, and critical watchlist.
    """
    conn = get_connection()
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            ensure_cache_rows(cur)
            if use_cache:
                cached = load_cached_stock_prediction(cur)
                if cached is not None:
                    return cached
            t0 = time.perf_counter()
            resp = assemble_stock_prediction(cur)
            duration_ms = int((time.perf_counter() - t0) * 1000)
            # Write-through: persist so repeat requests within the TTL return instantly.
            _save_model_result(
                cur,
                "stock_prediction",
                resp.forecast_engine,
                resp.model_dump(exclude={"model_status"}),
                duration_ms,
                f"Computed on demand ({len(resp.horizon_predictions)} active products)",
            )
            conn.commit()
            return resp.model_copy(
                update={"model_status": fetch_model_status(cur, "stock_prediction")}
            )
    finally:
        conn.close()


@app.get("/api/forecasting/model-status", response_model=AnalyticsModelStatusGroupResponse)
def get_model_status() -> AnalyticsModelStatusGroupResponse:
    """Fetch the latest training status metadata for all forecasting models.

    Returns:
        AnalyticsModelStatusGroupResponse: Status details for sales and stock models.
    """
    conn = get_connection()
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            return fetch_status_group(cur)
    finally:
        conn.close()


@app.post("/api/forecasting/retrain", response_model=AnalyticsRetrainResponse)
def retrain_models() -> AnalyticsRetrainResponse:
    """Retrain both forecasting models and persist refreshed payloads to cache.

    Returns:
        AnalyticsRetrainResponse: Success flag and human-readable status message.
    """
    ok, msg = run_retrain_all()
    return AnalyticsRetrainResponse(ok=ok, message=msg)


@app.post("/api/forecasting/clear-cache")
def clear_cache():
    """Mark all cached analytics model entries as stale.

    Returns:
        dict: Confirmation flag and status message.
    """
    mark_cache_stale()
    return {"ok": True, "message": "Forecasting cache marked stale."}


if __name__ == "__main__":
    import uvicorn

    port = int(os.getenv("FORECASTING_PORT", "8001"))
    uvicorn.run("main:app", host="0.0.0.0", port=port, reload=True)

"""Pydantic response schemas for Jonbrix Sales Forecasting & Stock Prediction."""

from __future__ import annotations

from typing import List, Literal, Optional
from pydantic import BaseModel


class AnalyticsModelStatus(BaseModel):
    """Execution metadata and freshness status for a cached analytics model."""

    model_key: str
    status: str
    engine: str
    message: str = ""
    last_trained_at: Optional[str] = None
    next_scheduled_run: Optional[str] = None
    training_duration_ms: Optional[int] = None


class AnalyticsModelStatusGroupResponse(BaseModel):
    """Grouped status payload covering both sales forecast and stock prediction models."""

    forecast_30d: AnalyticsModelStatus
    stock_prediction: AnalyticsModelStatus


class ForecastSeriesPoint(BaseModel):
    """Single daily observation or forecast point in the sales revenue time series."""

    date: str
    actual_sales: Optional[float] = None
    forecast_sales: float
    lower_bound: float
    upper_bound: float
    trend_component: Optional[float] = None
    weekly_component: Optional[float] = None
    yearly_component: Optional[float] = None
    seasonal_component: Optional[float] = None
    holidays_component: Optional[float] = None
    smoothed_sales: Optional[float] = None
    event_icon: Optional[str] = None


class ProductForecastItem(BaseModel):
    """Projected 30-day unit demand and reorder guidance for an active physical product."""

    product_id: int
    sku: str = ""
    product_name: str
    current_stock: int
    predicted_demand_30d: float
    reorder_by: Optional[str] = None
    confidence: float
    days_to_stockout: Optional[float] = None
    reorder_level: int = 10


class SalesForecastResponse(BaseModel):
    """Full response contract returned by ``GET /api/forecasting/sales``."""

    next_period_forecast: Optional[float] = None
    forecast_accuracy: Optional[float] = None
    trend_direction: str = "flat"
    series: List[ForecastSeriesPoint] = []
    product_forecasts: List[ProductForecastItem] = []
    model_status: Optional[AnalyticsModelStatus] = None
    served_from_cache: bool = False
    forecast_engine: str = "prophet"


class StockRiskStats(BaseModel):
    """Aggregate count of products per stockout risk tier."""

    high_risk: int = 0
    medium_risk: int = 0
    low_risk: int = 0
    avg_days_to_stockout: Optional[float] = None


class StockRiskAnalysisPoint(BaseModel):
    """Scatter-plot datum comparing stockout horizon against projected demand."""

    product_name: str
    days_to_stockout: Optional[float] = None
    predicted_demand_30d: float
    current_stock: int
    confidence: float


class StockHorizonPrediction(BaseModel):
    """Projected 7/14/30-day inventory balances and recommended reorder quantity."""

    product_id: int
    sku: str = ""
    product_name: str
    supplier_id: Optional[int] = None
    supplier_name: str = "Unassigned"
    current_stock: int
    incoming_stock: int = 0
    stock_7d: float
    stock_14d: float
    stock_30d: float
    recommended_order: int
    urgency: Literal["High", "Medium", "Low"]
    unit_price: float = 0.0
    reorder_level: int = 10


class CriticalStockItem(BaseModel):
    """Compact watchlist entry for out-of-stock or soon-to-stockout products."""

    product_id: int
    product_name: str
    days_to_stockout: float
    recommended_order: int


class StockPredictionResponse(BaseModel):
    """Full response contract returned by ``GET /api/forecasting/stock-prediction``."""

    risk_stats: StockRiskStats
    risk_analysis: List[StockRiskAnalysisPoint] = []
    horizon_predictions: List[StockHorizonPrediction] = []
    critical_items: List[CriticalStockItem] = []
    model_status: Optional[AnalyticsModelStatus] = None
    served_from_cache: bool = False
    forecast_engine: str = "hybrid_prophet_velocity_14d"


class AnalyticsRetrainResponse(BaseModel):
    """Outcome summary returned by ``POST /api/forecasting/retrain``."""

    ok: bool
    message: str

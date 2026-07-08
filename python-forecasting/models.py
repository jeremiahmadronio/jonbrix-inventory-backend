"""Pydantic response schemas for Jonbrix Sales Forecasting & Stock Prediction."""

from __future__ import annotations

from typing import List, Literal, Optional
from pydantic import BaseModel


class AnalyticsModelStatus(BaseModel):
    model_key: str
    status: str
    engine: str
    message: str = ""
    last_trained_at: Optional[str] = None
    next_scheduled_run: Optional[str] = None
    training_duration_ms: Optional[int] = None


class AnalyticsModelStatusGroupResponse(BaseModel):
    forecast_30d: AnalyticsModelStatus
    stock_prediction: AnalyticsModelStatus


class ForecastSeriesPoint(BaseModel):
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
    next_period_forecast: Optional[float] = None
    forecast_accuracy: Optional[float] = None
    trend_direction: str = "flat"
    series: List[ForecastSeriesPoint] = []
    product_forecasts: List[ProductForecastItem] = []
    model_status: Optional[AnalyticsModelStatus] = None
    served_from_cache: bool = False
    forecast_engine: str = "prophet"


class StockRiskStats(BaseModel):
    high_risk: int = 0
    medium_risk: int = 0
    low_risk: int = 0
    avg_days_to_stockout: Optional[float] = None


class StockRiskAnalysisPoint(BaseModel):
    product_name: str
    days_to_stockout: Optional[float] = None
    predicted_demand_30d: float
    current_stock: int
    confidence: float


class StockHorizonPrediction(BaseModel):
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
    product_id: int
    product_name: str
    days_to_stockout: float
    recommended_order: int


class StockPredictionResponse(BaseModel):
    risk_stats: StockRiskStats
    risk_analysis: List[StockRiskAnalysisPoint] = []
    horizon_predictions: List[StockHorizonPrediction] = []
    critical_items: List[CriticalStockItem] = []
    model_status: Optional[AnalyticsModelStatus] = None
    served_from_cache: bool = False
    forecast_engine: str = "hybrid_prophet_velocity_14d"


class AnalyticsRetrainResponse(BaseModel):
    ok: bool
    message: str

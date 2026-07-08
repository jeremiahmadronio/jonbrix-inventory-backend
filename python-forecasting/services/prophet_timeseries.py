"""Prophet daily revenue & demand fit with SSA denoising; returns None if history is insufficient."""

from __future__ import annotations

import logging
from datetime import date, timedelta
from typing import List, Optional, Tuple

import numpy as np

# Silence noisy Prophet/CmdStanPy logs
logging.getLogger("cmdstanpy").setLevel(logging.ERROR)
logging.getLogger("prophet").setLevel(logging.ERROR)

log = logging.getLogger("jonbrix.prophet_ts")

MIN_DAYS_FOR_PROPHET = 30


def run_ssa_denoise(series: List[float], L: int = 14, keep_components: int = 4) -> np.ndarray:
    """Applies Singular Spectrum Analysis (SSA) to denoise a time series."""
    y = np.array(series, dtype=float)
    N = len(y)

    # Interpolate NaN gaps before SSA decomposition
    mask = np.isnan(y)
    if mask.any():
        try:
            from scipy import interpolate

            indices = np.arange(N)
            y_valid = y[~mask]
            idx_valid = indices[~mask]
            if len(y_valid) >= 2:
                f = interpolate.interp1d(idx_valid, y_valid, kind="linear", fill_value="extrapolate")
                y[mask] = f(indices[mask])
            else:
                y[mask] = 0.0
        except Exception:
            y[mask] = 0.0

    L = min(L, max(2, N // 2))
    K = N - L + 1
    if K < 2:
        return y

    # 1. Embedding
    X = np.zeros((L, K))
    for i in range(K):
        X[:, i] = y[i : i + L]

    # 2. Decomposition (SVD)
    U, S, V = np.linalg.svd(X, full_matrices=False)

    # 3. Grouping & Reconstruction
    r = min(keep_components, L, K)
    X_reconstructed = np.zeros((L, K))
    for i in range(r):
        X_reconstructed += S[i] * np.outer(U[:, i], V[i, :])

    # 4. Diagonal Averaging
    y_denoised = np.zeros(N)
    for i in range(N):
        j_min = max(0, i - K + 1)
        j_max = min(i, L - 1)
        count = 0
        for j in range(j_min, j_max + 1):
            y_denoised[i] += X_reconstructed[j, i - j]
            count += 1
        y_denoised[i] /= count

    return y_denoised


def smooth_series(series: np.ndarray, window: int = 3) -> np.ndarray:
    """Edge-padded rolling mean to smooth prediction jitter without boundary cliff drops."""
    if len(series) < window or window <= 1:
        return series
    pad_left = window // 2
    pad_right = window - 1 - pad_left
    padded = np.pad(series, (pad_left, pad_right), mode="edge")
    return np.convolve(padded, np.ones(window) / window, mode="valid")


def run_prophet_daily_forecast(
    start: date,
    days: int,
    actuals: List[float],
    forecast_periods: int = 30,
) -> Optional[Tuple]:
    try:
        import pandas as pd
        from prophet import Prophet
    except ImportError as e:
        log.warning("Prophet not available: %s", e)
        return None

    if days < MIN_DAYS_FOR_PROPHET or len(actuals) != days:
        return None

    non_zero_days = sum(1 for x in actuals if not np.isnan(x) and x > 1e-6)
    if non_zero_days < 10:
        return None

    try:
        denoised_y = run_ssa_denoise(actuals, L=21, keep_components=3)
    except Exception as e:
        log.warning("SSA Denoising failed, falling back to raw actuals: %s", e)
        denoised_y = np.array(actuals, dtype=float)

    ds_list = [start + timedelta(days=i) for i in range(days)]
    df = pd.DataFrame({"ds": pd.to_datetime(ds_list), "y": denoised_y})

    noise_sigma = float(np.nanstd(np.array(actuals, dtype=float) - denoised_y))
    interval_buffer = noise_sigma * 1.65

    use_weekly = days >= 28

    try:
        m = Prophet(
            daily_seasonality=False,
            weekly_seasonality=use_weekly,
            yearly_seasonality="auto",
            seasonality_mode="additive",
            interval_width=0.95,
            changepoint_prior_scale=0.05,
            seasonality_prior_scale=1.0,
            holidays_prior_scale=1.0,
        )
        try:
            m.add_country_holidays(country_name="PH")
        except Exception:
            pass
        m.fit(df)
        fc_in = m.predict(df)
    except Exception as e:
        log.warning("Prophet fit failed: %s", e)
        return None

    yhat = smooth_series(fc_in["yhat"].to_numpy(dtype=float))
    yhat_lower = smooth_series(fc_in["yhat_lower"].to_numpy(dtype=float) - interval_buffer)
    yhat_upper = smooth_series(fc_in["yhat_upper"].to_numpy(dtype=float) + interval_buffer)
    trend = smooth_series(fc_in["trend"].to_numpy(dtype=float))

    weekly = smooth_series(fc_in["weekly"].to_numpy(dtype=float)) if "weekly" in fc_in.columns else np.zeros(days)
    yearly = smooth_series(fc_in["yearly"].to_numpy(dtype=float)) if "yearly" in fc_in.columns else np.zeros(days)

    terms_col = "multiplicative_terms" if m.seasonality_mode == "multiplicative" else "additive_terms"
    holidays = fc_in["holidays"].to_numpy(dtype=float) if "holidays" in fc_in.columns else np.zeros(days)
    seasonal = smooth_series(fc_in[terms_col].to_numpy(dtype=float) - holidays)

    # Clip additive yhat to >= 0 before computing fallback in-sample sMAPE
    y = np.array(actuals, dtype=float)
    yhat_nonneg = np.maximum(yhat, 0.0)
    mask = (~np.isnan(y)) & ((y > 1e-6) | (yhat_nonneg > 0.1))
    if mask.sum() >= 3:
        smape = float(
            np.mean(
                2 * np.abs(y[mask] - yhat_nonneg[mask]) / (np.abs(y[mask]) + np.abs(yhat_nonneg[mask]))
            )
            * 100.0
        )
        accuracy = max(0.0, min(100.0, 100.0 - (smape * 0.5)))
    else:
        accuracy = float("nan")

    try:
        future = m.make_future_dataframe(periods=forecast_periods, include_history=False)
        fc_out = m.predict(future)
        fyhat = smooth_series(fc_out["yhat"].to_numpy(dtype=float))
        next_period_sum = float(np.maximum(0.0, fyhat).sum())
        flo = smooth_series(fc_out["yhat_lower"].to_numpy(dtype=float) - interval_buffer)
        fhi = smooth_series(fc_out["yhat_upper"].to_numpy(dtype=float) + interval_buffer)
        ftrend = smooth_series(fc_out["trend"].to_numpy(dtype=float))
        fweekly = smooth_series(fc_out["weekly"].to_numpy(dtype=float)) if "weekly" in fc_out.columns else np.zeros(len(fyhat))
        fyearly = smooth_series(fc_out["yearly"].to_numpy(dtype=float)) if "yearly" in fc_out.columns else np.zeros(len(fyhat))
        fholidays = fc_out["holidays"].to_numpy(dtype=float) if "holidays" in fc_out.columns else np.zeros(len(fyhat))
        fseasonal = smooth_series(fc_out[terms_col].to_numpy(dtype=float) - fholidays)

        f_mid = max(1, len(fyhat) // 2)
        f1 = float(np.mean(np.maximum(0.0, fyhat[:f_mid])))
        f2 = float(np.mean(np.maximum(0.0, fyhat[f_mid:])))
        direction = "up" if f2 > f1 * 1.03 else ("down" if f2 < f1 * 0.97 else "flat")
    except Exception as e:
        log.warning("Prophet future prediction failed: %s", e)
        direction = "flat"
        fyhat = flo = fhi = ftrend = fweekly = fyearly = fholidays = fseasonal = np.zeros(0)
        next_period_sum = 0.0

    return (
        yhat,
        yhat_lower,
        yhat_upper,
        trend,
        weekly,
        yearly,
        seasonal,
        holidays,
        next_period_sum,
        accuracy,
        direction,
        fyhat,
        flo,
        fhi,
        ftrend,
        fweekly,
        fyearly,
        fseasonal,
        fholidays,
        denoised_y,
    )

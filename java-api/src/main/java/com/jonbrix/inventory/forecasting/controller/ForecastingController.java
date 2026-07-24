package com.jonbrix.inventory.forecasting.controller;

import com.jonbrix.inventory.forecasting.service.ForecastingProxyService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints that proxy forecasting requests to the Python forecasting
 * service: sales forecast, stock prediction, model status, retrain, and cache
 * clearing. Thin controller delegating to {@link ForecastingProxyService}.
 */
@RestController
@RequestMapping("/api/forecasting")
@RequiredArgsConstructor
public class ForecastingController {

    private final ForecastingProxyService forecastingProxyService;

    /** Returns the sales forecast for the given number of days, optionally using the cache. */
    @GetMapping(value = "/sales", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getSalesForecast(
            @RequestParam(defaultValue = "90") int days,
            @RequestParam(name = "use_cache", defaultValue = "true") boolean useCache
    ) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(forecastingProxyService.getSalesForecast(days, useCache));
    }

    /** Returns the stock-level prediction, optionally using the cache. */
    @GetMapping(value = "/stock-prediction", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getStockPrediction(
            @RequestParam(name = "use_cache", defaultValue = "true") boolean useCache
    ) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(forecastingProxyService.getStockPrediction(useCache));
    }

    /** Returns the current forecasting model status. */
    @GetMapping(value = "/model-status", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> getModelStatus() {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(forecastingProxyService.getModelStatus());
    }

    /** Triggers a retrain of the forecasting models. */
    @PostMapping(value = "/retrain", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> retrain(Authentication authentication) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(forecastingProxyService.retrainModels(actor));
    }

    /** Clears the forecasting result cache. */
    @PostMapping(value = "/clear-cache", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> clearCache(Authentication authentication) {
        String actor = authentication != null ? authentication.getName() : null;
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .body(forecastingProxyService.clearCache(actor));
    }
}

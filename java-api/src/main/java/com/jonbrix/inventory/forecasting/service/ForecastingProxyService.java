package com.jonbrix.inventory.forecasting.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Proxies forecasting HTTP requests from Spring Boot to the python-forecasting FastAPI microservice.
 */
@Service
@RequiredArgsConstructor
public class ForecastingProxyService {

    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    @Value("${app.forecasting.base-url}")
    private String baseUrl;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public String getSalesForecast(int days, boolean useCache) {
        return sendGet("/api/forecasting/sales?days=" + days + "&use_cache=" + useCache);
    }

    public String getStockPrediction(boolean useCache) {
        return sendGet("/api/forecasting/stock-prediction?use_cache=" + useCache);
    }

    public String getModelStatus() {
        return sendGet("/api/forecasting/model-status");
    }

    @Transactional
    public String retrainModels(String actorUsername) {
        String body = sendPost("/api/forecasting/retrain");
        recordAudit(actorUsername, "RETRAIN_MODELS", "Manually triggered Prophet forecasting model retraining");
        return body;
    }

    @Transactional
    public String clearCache(String actorUsername) {
        String body = sendPost("/api/forecasting/clear-cache");
        recordAudit(actorUsername, "CLEAR_FORECAST_CACHE", "Marked Prophet forecasting cache as stale");
        return body;
    }

    private String sendGet(String path) {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(stripTrailingSlash(baseUrl) + path))
                .timeout(Duration.ofMinutes(2))
                .GET()
                .build();
        return execute(req);
    }

    private String sendPost(String path) {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(stripTrailingSlash(baseUrl) + path))
                .timeout(Duration.ofMinutes(3))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();
        return execute(req);
    }

    private String execute(HttpRequest req) {
        try {
            HttpResponse<String> response = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new BadRequestException(
                        "Forecasting service returned HTTP " + response.statusCode() + ": " + response.body()
                );
            }
            return response.body();
        } catch (IOException e) {
            throw new BadRequestException(
                    "Forecasting service is starting up or unreachable at " + baseUrl + ". Please try again in a few seconds."
            );
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BadRequestException("Forecasting request was interrupted.");
        }
    }

    private void recordAudit(String actorUsername, String action, String details) {
        if (actorUsername == null || actorUsername.isBlank()) {
            return;
        }
        User actor = userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
        if (actor == null) {
            return;
        }
        AuditLog log = AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType("forecasting")
                .entityId(null)
                .details(details)
                .build();
        auditLogRepository.save(log);
    }

    private String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}

package com.jonbrix.inventory.forecasting.service;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Automatically starts the local python-forecasting microservice when Spring Boot boots
 * (when app.forecasting.auto-start=true) and stops it cleanly on shutdown.
 * In Docker deployments, set FORECASTING_AUTO_START=false so Docker Compose manages the container.
 */
@Slf4j
@Component
public class PythonForecastingProcessManager {

    @Value("${app.forecasting.base-url}")
    private String baseUrl;

    @Value("${app.forecasting.auto-start}")
    private boolean autoStart;

    private volatile Process pythonProcess;

    @EventListener(ApplicationReadyEvent.class)
    public void startIfEnabled() {
        if (!autoStart) {
            log.info("Python forecasting auto-start is disabled (expecting external/Docker service at {}).", baseUrl);
            return;
        }

        if (isHealthy()) {
            log.info("Python forecasting service is already running at {}.", baseUrl);
            return;
        }

        Path serviceDir = resolveForecastingDir();
        if (serviceDir == null) {
            log.warn("Could not locate python-forecasting directory. Skipping auto-start.");
            return;
        }

        Path pythonExe = resolveVenvPython(serviceDir);
        if (pythonExe == null) {
            log.warn("Could not locate .venv Python executable inside {}. Run pip install first.", serviceDir);
            return;
        }

        URI uri = URI.create(baseUrl);
        int port = uri.getPort() > 0 ? uri.getPort() : 8001;
        String host = (uri.getHost() != null && !uri.getHost().isBlank()) ? uri.getHost() : "127.0.0.1";

        List<String> command = List.of(
                pythonExe.toAbsolutePath().toString(),
                "-m", "uvicorn",
                "main:app",
                "--host", host,
                "--port", String.valueOf(port)
        );

        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.directory(serviceDir.toFile());
            pb.redirectErrorStream(true);
            Process process = pb.start();
            this.pythonProcess = process;

            Thread logPump = new Thread(() -> pipeLogs(process), "python-forecasting-logs");
            logPump.setDaemon(true);
            logPump.start();

            log.info("Started python-forecasting microservice (PID {}) at {}:{}", process.pid(), host, port);
        } catch (IOException e) {
            log.error("Failed to auto-start python-forecasting microservice: {}", e.getMessage());
        }
    }

    @PreDestroy
    public void stopOnShutdown() {
        Process proc = this.pythonProcess;
        if (proc == null || !proc.isAlive()) {
            return;
        }
        log.info("Stopping python-forecasting microservice (PID {})...", proc.pid());
        proc.descendants().forEach(ProcessHandle::destroy);
        proc.destroy();
        try {
            if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                proc.descendants().forEach(ProcessHandle::destroyForcibly);
                proc.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            proc.destroyForcibly();
        }
    }

    private boolean isHealthy() {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(1))
                    .build();
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(stripTrailingSlash(baseUrl) + "/health"))
                    .timeout(Duration.ofSeconds(2))
                    .GET()
                    .build();
            HttpResponse<Void> res = client.send(req, HttpResponse.BodyHandlers.discarding());
            return res.statusCode() >= 200 && res.statusCode() < 300;
        } catch (Exception ignored) {
            return false;
        }
    }

    private Path resolveForecastingDir() {
        Path cwd = Paths.get("").toAbsolutePath().normalize();
        List<Path> candidates = List.of(
                cwd.resolve("python-forecasting"),
                cwd.resolve("../python-forecasting").normalize(),
                cwd.resolve("../../python-forecasting").normalize()
        );
        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate) && Files.isRegularFile(candidate.resolve("main.py"))) {
                return candidate;
            }
        }
        return null;
    }

    private Path resolveVenvPython(Path serviceDir) {
        List<Path> candidates = List.of(
                serviceDir.resolve(".venv/Scripts/python.exe"),
                serviceDir.resolve(".venv/bin/python")
        );
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private void pipeLogs(Process process) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                log.info("[python-forecasting] {}", line);
            }
        } catch (IOException ignored) {
            // Stream closed when process terminates
        }
    }

    private String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}

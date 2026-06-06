package com.jonbrix.inventory.analytics.model;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

@Entity
@Table(name = "analytics_model_runs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AnalyticsModelRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "run_id")
    private Long runId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "model_key", nullable = false)
    private AnalyticsModelCache modelCache;

    @Column(name = "model_engine", nullable = false, length = 30)
    @Builder.Default
    private String modelEngine = "prophet";

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "message", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String message = "";

    @CreationTimestamp
    @Column(name = "started_at", nullable = false, updatable = false)
    private OffsetDateTime startedAt;

    @Column(name = "finished_at")
    private OffsetDateTime finishedAt;

    @Column(name = "duration_ms")
    private Integer durationMs;
}

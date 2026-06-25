package com.jonbrix.inventory.returns.model;

import com.jonbrix.inventory.sales.model.Sale;
import com.jonbrix.inventory.shared.security.AesStringConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "customer_returns")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerReturn {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "return_id")
    private Long returnId;

    @Column(name = "rma_number", nullable = false, unique = true, length = 50)
    private String rmaNumber;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Sale sale;

    @Column(name = "return_date", nullable = false)
    @Builder.Default
    private LocalDate returnDate = LocalDate.now();

    @Column(name = "return_type", nullable = false, length = 50)
    private String returnType;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "Pending";

    @Column(name = "previous_status", length = 30)
    private String previousStatus;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "refund_amount", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal refundAmount = BigDecimal.ZERO;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "purged_at")
    private OffsetDateTime purgedAt;

    @OneToMany(mappedBy = "customerReturn", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<CustomerReturnItem> items = new ArrayList<>();
}

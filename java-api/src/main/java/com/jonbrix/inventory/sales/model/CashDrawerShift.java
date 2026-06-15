package com.jonbrix.inventory.sales.model;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.shared.security.AesStringConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "cash_drawer_shifts")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CashDrawerShift {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "shift_id")
    private Long shiftId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pos_terminal_id")
    private PosTerminal posTerminal;

    @Column(name = "starting_cash", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal startingCash = BigDecimal.ZERO;

    @Column(name = "cash_sales", nullable = false, precision = 12, scale = 2)
    @Builder.Default
    private BigDecimal cashSales = BigDecimal.ZERO;

    @Column(name = "actual_count", precision = 12, scale = 2)
    private BigDecimal actualCount;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "shift_notes", columnDefinition = "TEXT")
    private String shiftNotes;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "Open";

    @CreationTimestamp
    @Column(name = "opened_at", nullable = false, updatable = false)
    private OffsetDateTime openedAt;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;
}

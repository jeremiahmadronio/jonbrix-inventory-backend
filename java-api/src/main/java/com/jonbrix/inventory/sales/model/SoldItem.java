package com.jonbrix.inventory.sales.model;

import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "sold_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SoldItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sold_item_id")
    private Long soldItemId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "invoice_id", nullable = false)
    private Sale sale;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "mechanic_id")
    private Mechanic mechanic;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "unit_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal unitPrice;

    @Column(name = "mechanic_payout_status", length = 30)
    @Builder.Default
    private String mechanicPayoutStatus = "Unpaid";
}

package com.jonbrix.inventory.returns.model;

import com.jonbrix.inventory.catalog.model.Product;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "customer_return_items")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerReturnItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "item_id")
    private Long itemId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "return_id", nullable = false)
    private CustomerReturn customerReturn;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "product_id", nullable = false)
    private Product product;

    @Column(name = "quantity", nullable = false)
    private Integer quantity;

    @Column(name = "is_defective", nullable = false)
    @Builder.Default
    private Boolean isDefective = false;

    @Column(name = "is_damaged", nullable = false)
    @Builder.Default
    private Boolean isDamaged = false;
}

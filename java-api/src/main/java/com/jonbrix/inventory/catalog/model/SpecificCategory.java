package com.jonbrix.inventory.catalog.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
        name = "specific_categories",
        uniqueConstraints = @UniqueConstraint(columnNames = {"category_id", "name"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SpecificCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "specific_category_id")
    private Long specificCategoryId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "category_id", nullable = false)
    private Category category;

    @Column(name = "name", nullable = false, length = 100)
    private String name;
}

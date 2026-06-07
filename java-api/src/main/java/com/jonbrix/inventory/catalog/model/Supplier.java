package com.jonbrix.inventory.catalog.model;

import com.jonbrix.inventory.shared.security.AesStringConverter;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;

@Entity
@Table(name = "suppliers")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Supplier {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "supplier_id")
    private Long supplierId;

    @Column(name = "supplier_name", nullable = false, length = 255)
    private String supplierName;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "address", columnDefinition = "TEXT")
    private String address;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "email", length = 255)
    private String email;

    @Convert(converter = AesStringConverter.class)
    @Column(name = "contact_number", length = 255)
    private String contactNumber;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "Active";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    @Column(name = "purged_at")
    private OffsetDateTime purgedAt;
}

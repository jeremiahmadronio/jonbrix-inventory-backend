package com.jonbrix.inventory.auth.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(
        name = "permissions",
        uniqueConstraints = @UniqueConstraint(columnNames = {"module_name", "action_name"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Permission {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "permission_id")
    private Long permissionId;

    @Column(name = "module_name", nullable = false, length = 100)
    private String moduleName;

    @Column(name = "action_name", nullable = false, length = 50)
    private String actionName;
}

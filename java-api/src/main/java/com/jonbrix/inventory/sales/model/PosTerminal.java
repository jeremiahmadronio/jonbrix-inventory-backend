package com.jonbrix.inventory.sales.model;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "pos_terminals")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PosTerminal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "terminal_id")
    private Long terminalId;

    @Column(name = "terminal_name", nullable = false, unique = true, length = 100)
    private String terminalName;

    @Column(name = "location", length = 255)
    private String location;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "Active";
}

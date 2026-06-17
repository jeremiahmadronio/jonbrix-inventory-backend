package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.PosTerminal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface PosTerminalRepository extends JpaRepository<PosTerminal, Long> {

    Optional<PosTerminal> findFirstByStatusOrderByTerminalIdAsc(String status);
}

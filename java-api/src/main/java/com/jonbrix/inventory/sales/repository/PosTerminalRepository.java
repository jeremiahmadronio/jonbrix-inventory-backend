package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.PosTerminal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Spring Data repository for {@link PosTerminal}. Provides a lookup for the
 * first terminal in a given status.
 */
@Repository
public interface PosTerminalRepository extends JpaRepository<PosTerminal, Long> {

    Optional<PosTerminal> findFirstByStatusOrderByTerminalIdAsc(String status);
}

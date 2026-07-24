package com.jonbrix.inventory.mechanics.repository;

import com.jonbrix.inventory.mechanics.model.Mechanic;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * Spring Data repository for {@link Mechanic}. Provides non-archived lookups,
 * active counts, and name uniqueness checks excluding soft-deleted/archived rows.
 */
@Repository
public interface MechanicRepository extends JpaRepository<Mechanic, Long>, JpaSpecificationExecutor<Mechanic> {

    @Query("""
            SELECT m FROM Mechanic m
            WHERE m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status <> 'Archived'
            """)
    List<Mechanic> findAllNonArchived();

    @Query("""
            SELECT m FROM Mechanic m
            WHERE m.mechanicId = :id
              AND m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status <> 'Archived'
            """)
    Optional<Mechanic> findActiveById(@Param("id") Long id);

    @Query("""
            SELECT COUNT(m) FROM Mechanic m
            WHERE m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status = 'Active'
            """)
    long countActive();

    @Query("""
            SELECT COUNT(m) > 0 FROM Mechanic m
            WHERE m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status <> 'Archived'
              AND LOWER(m.fullName) = LOWER(:fullName)
            """)
    boolean existsActiveByFullNameIgnoreCase(@Param("fullName") String fullName);

    @Query("""
            SELECT COUNT(m) > 0 FROM Mechanic m
            WHERE m.deletedAt IS NULL
              AND m.purgedAt IS NULL
              AND m.status <> 'Archived'
              AND m.mechanicId <> :excludeId
              AND LOWER(m.fullName) = LOWER(:fullName)
            """)
    boolean existsOtherActiveByFullNameIgnoreCase(
            @Param("fullName") String fullName,
            @Param("excludeId") Long excludeId
    );
}

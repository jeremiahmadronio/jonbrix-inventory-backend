package com.jonbrix.inventory.mechanics.repository;

import com.jonbrix.inventory.mechanics.model.MechanicPayout;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;

/**
 * Spring Data repository for {@link MechanicPayout}, providing payout history per
 * mechanic (with the processing user eagerly fetched) and paid-out totals, both
 * for a single mechanic and grouped across many.
 */
@Repository
public interface MechanicPayoutRepository extends JpaRepository<MechanicPayout, Long> {

    @Query("""
            SELECT mp FROM MechanicPayout mp
            LEFT JOIN FETCH mp.processedBy
            WHERE mp.mechanic.mechanicId = :mechanicId
            ORDER BY mp.payoutDate DESC, mp.payoutId DESC
            """)
    List<MechanicPayout> findByMechanicIdWithProcessor(@Param("mechanicId") Long mechanicId);

    @Query("""
            SELECT COALESCE(SUM(mp.amount), 0)
            FROM MechanicPayout mp
            WHERE mp.mechanic.mechanicId = :mechanicId
            """)
    BigDecimal sumAmountByMechanicId(@Param("mechanicId") Long mechanicId);

    @Query("""
            SELECT mp.mechanic.mechanicId AS mechanicId, COALESCE(SUM(mp.amount), 0) AS totalPaidOut
            FROM MechanicPayout mp
            WHERE mp.mechanic.mechanicId IN :mechanicIds
            GROUP BY mp.mechanic.mechanicId
            """)
    List<MechanicPayoutSumProjection> sumAmountByMechanicIds(@Param("mechanicIds") List<Long> mechanicIds);

    interface MechanicPayoutSumProjection {
        Long getMechanicId();
        BigDecimal getTotalPaidOut();
    }
}

package com.jonbrix.inventory.sales.repository;

import com.jonbrix.inventory.sales.model.CashDrawerShift;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.Optional;

@Repository
public interface CashDrawerShiftRepository
        extends JpaRepository<CashDrawerShift, Long>, JpaSpecificationExecutor<CashDrawerShift> {

    @Query("SELECT COALESCE(SUM(s.startingCash), 0) FROM CashDrawerShift s")
    BigDecimal sumTotalStartingCash();

    @Query("SELECT COALESCE(SUM(s.cashSales), 0) FROM CashDrawerShift s")
    BigDecimal sumTotalCashSales();

    Optional<CashDrawerShift> findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(Long userId, String status);
}

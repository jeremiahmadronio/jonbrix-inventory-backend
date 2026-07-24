package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Builds the cashier-shift table of the reports overview from shifts whose
 * opening date falls inside the report range.
 */
@Component
@RequiredArgsConstructor
class CashierShiftReportAssembler {

    private final CashDrawerShiftRepository shiftRepository;

    /** The cashier-shift rows consumed by the reports overview. */
    record Section(List<ReportsOverviewResponse.CashierShiftRow> shiftRows) {
    }

    Section assemble(LocalDate fromDate, LocalDate toDate) {
        List<ReportsOverviewResponse.CashierShiftRow> shiftRows = shiftRepository.findAll().stream()
                .filter(sh -> ReportSupport.isWithinDateRange(ReportSupport.toLocalDate(sh.getOpenedAt()), fromDate, toDate))
                .sorted(Comparator.comparing(CashDrawerShift::getOpenedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(sh -> {
                    BigDecimal starting = sh.getStartingCash() != null ? sh.getStartingCash() : BigDecimal.ZERO;
                    BigDecimal cashSales = sh.getCashSales() != null ? sh.getCashSales() : BigDecimal.ZERO;
                    BigDecimal expected = starting.add(cashSales).setScale(2, RoundingMode.HALF_UP);
                    BigDecimal actual = sh.getActualCount() != null
                            ? sh.getActualCount().setScale(2, RoundingMode.HALF_UP)
                            : null;
                    return ReportsOverviewResponse.CashierShiftRow.builder()
                            .cashier(sh.getUser() != null ? sh.getUser().getFullName() : "System")
                            .opened(ReportSupport.formatDate(ReportSupport.toLocalDate(sh.getOpenedAt())))
                            .starting(starting.setScale(2, RoundingMode.HALF_UP))
                            .sales(cashSales.setScale(2, RoundingMode.HALF_UP))
                            .expected(expected)
                            .actual(actual)
                            .status(sh.getStatus())
                            .build();
                })
                .toList();

        return new Section(shiftRows);
    }
}

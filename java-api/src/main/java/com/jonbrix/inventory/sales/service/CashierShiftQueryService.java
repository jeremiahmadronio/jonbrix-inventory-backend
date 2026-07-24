package com.jonbrix.inventory.sales.service;

import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CashierShiftSummaryResponse;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Read-only cashier-shift reporting: the drawer totals summary and the paginated
 * shift listing used by the sales admin screen. Shift lifecycle operations live
 * in {@link PosShiftService}.
 */
@Service
@RequiredArgsConstructor
public class CashierShiftQueryService {

    private static final ZoneOffset STORE_OFFSET = ZoneOffset.ofHours(8);

    private final CashDrawerShiftRepository shiftRepository;

    /** Returns the summed starting cash, cash sales and expected cash across all shifts. */
    @Transactional(readOnly = true)
    public CashierShiftSummaryResponse getCashierShiftSummary() {
        BigDecimal starting = shiftRepository.sumTotalStartingCash();
        BigDecimal cashSales = shiftRepository.sumTotalCashSales();
        if (starting == null) starting = BigDecimal.ZERO;
        if (cashSales == null) cashSales = BigDecimal.ZERO;
        BigDecimal expected = starting.add(cashSales);

        return CashierShiftSummaryResponse.builder()
                .totalStartingCash(starting.setScale(2, RoundingMode.HALF_UP))
                .totalCashSales(cashSales.setScale(2, RoundingMode.HALF_UP))
                .totalExpectedCash(expected.setScale(2, RoundingMode.HALF_UP))
                .build();
    }

    /** Lists cashier shifts with pagination and optional status/date filters. */
    @Transactional(readOnly = true)
    public PagedResponse<CashierShiftRowResponse> listCashierShifts(
            int page,
            int size,
            String status,
            LocalDate fromDate,
            LocalDate toDate
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String trimmedStatus = status == null ? "" : status.trim();

        Specification<CashDrawerShift> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (!trimmedStatus.isEmpty() && !"ALL".equalsIgnoreCase(trimmedStatus)) {
                predicates.add(cb.equal(cb.lower(root.get("status")), trimmedStatus.toLowerCase(Locale.ENGLISH)));
            }
            if (fromDate != null) {
                OffsetDateTime startOfDay = fromDate.atStartOfDay().atOffset(STORE_OFFSET);
                predicates.add(cb.greaterThanOrEqualTo(root.get("openedAt"), startOfDay));
            }
            if (toDate != null) {
                OffsetDateTime endOfDay = toDate.plusDays(1).atStartOfDay().atOffset(STORE_OFFSET);
                predicates.add(cb.lessThan(root.get("openedAt"), endOfDay));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.desc("openedAt"))
        );

        Page<CashDrawerShift> result = shiftRepository.findAll(spec, pageable);
        List<CashierShiftRowResponse> rows = result.getContent().stream().map(this::toShiftRow).toList();

        return PagedResponse.<CashierShiftRowResponse>builder()
                .items(rows)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    private CashierShiftRowResponse toShiftRow(CashDrawerShift shift) {
        BigDecimal starting = shift.getStartingCash() == null ? BigDecimal.ZERO : shift.getStartingCash();
        BigDecimal cashSales = shift.getCashSales() == null ? BigDecimal.ZERO : shift.getCashSales();
        BigDecimal expected = starting.add(cashSales);

        return CashierShiftRowResponse.builder()
                .shiftId(shift.getShiftId())
                .cashierName(shift.getUser() != null ? shift.getUser().getFullName() : "Cashier")
                .startingCash(starting.setScale(2, RoundingMode.HALF_UP))
                .cashSales(cashSales.setScale(2, RoundingMode.HALF_UP))
                .totalExpected(expected.setScale(2, RoundingMode.HALF_UP))
                .actualCount(shift.getActualCount() != null
                        ? shift.getActualCount().setScale(2, RoundingMode.HALF_UP)
                        : null)
                .shiftNotes(shift.getShiftNotes())
                .status(shift.getStatus())
                .openedAt(shift.getOpenedAt())
                .closedAt(shift.getClosedAt())
                .build();
    }
}

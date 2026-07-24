package com.jonbrix.inventory.sales.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CloseShiftRequest;
import com.jonbrix.inventory.sales.dto.StartShiftRequest;
import com.jonbrix.inventory.sales.model.CashDrawerShift;
import com.jonbrix.inventory.sales.model.PosTerminal;
import com.jonbrix.inventory.sales.repository.CashDrawerShiftRepository;
import com.jonbrix.inventory.sales.repository.PosTerminalRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;

/**
 * Owns the cash-drawer shift lifecycle: opening a shift, closing it with an
 * actual cash count, reading the caller's active shift, and tracking cash sales
 * on the open drawer. Audit entries are written through the shared
 * {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class PosShiftService {

    private final CashDrawerShiftRepository shiftRepository;
    private final PosTerminalRepository terminalRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;

    /** Returns the caller's open shift, or {@code null} when they have none. */
    @Transactional(readOnly = true)
    public CashierShiftRowResponse getActiveShift(String username) {
        User user = resolveUser(username);
        if (user == null) {
            return null;
        }
        return shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(user.getUserId(), "Open")
                .map(this::toShiftRow)
                .orElse(null);
    }

    /** Opens a new cash-drawer shift for the caller, rejecting a second open shift. */
    @Transactional
    public CashierShiftRowResponse startShift(StartShiftRequest request, String username) {
        User user = resolveUser(username);
        if (user == null) {
            throw new BadRequestException("Authenticated user not found.");
        }

        boolean hasOpen = shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(user.getUserId(), "Open")
                .isPresent();
        if (hasOpen) {
            throw new BadRequestException("You already have an active open shift.");
        }

        PosTerminal terminal = terminalRepository.findFirstByStatusOrderByTerminalIdAsc("Active").orElse(null);
        BigDecimal startingCash = request.getStartingCash().setScale(2, RoundingMode.HALF_UP);
        String notes = request.getShiftNotes() == null ? null : request.getShiftNotes().trim();

        CashDrawerShift shift = CashDrawerShift.builder()
                .user(user)
                .posTerminal(terminal)
                .startingCash(startingCash)
                .cashSales(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .shiftNotes(notes != null && !notes.isEmpty() ? notes : null)
                .status("Open")
                .build();

        CashDrawerShift saved = shiftRepository.save(shift);
        auditRecorder.record(user, "CREATE", "CashDrawerShift", null,
                "Started POS shift with starting cash ₱" + startingCash);

        return toShiftRow(saved);
    }

    /** Closes an open shift, recording the counted cash and optional notes. */
    @Transactional
    public CashierShiftRowResponse closeShift(Long shiftId, CloseShiftRequest request, String username) {
        User user = resolveUser(username);
        CashDrawerShift shift = shiftRepository.findById(shiftId)
                .orElseThrow(() -> new ResourceNotFoundException("Cash drawer shift not found."));

        if (!"Open".equalsIgnoreCase(shift.getStatus())) {
            throw new BadRequestException("This shift is already closed.");
        }

        BigDecimal actualCount = request.getActualCount().setScale(2, RoundingMode.HALF_UP);
        shift.setActualCount(actualCount);
        if (request.getShiftNotes() != null && !request.getShiftNotes().trim().isEmpty()) {
            shift.setShiftNotes(request.getShiftNotes().trim());
        }
        shift.setStatus("Closed");
        shift.setClosedAt(OffsetDateTime.now());

        CashDrawerShift saved = shiftRepository.save(shift);
        auditRecorder.record(user, "UPDATE", "CashDrawerShift", null,
                "Closed POS shift #" + saved.getShiftId() + " with actual cash count ₱" + actualCount);

        return toShiftRow(saved);
    }

    /**
     * Returns the caller's open shift for sale processing, or throws when they
     * have not started a shift yet. Used internally by POS checkout.
     */
    @Transactional(readOnly = true)
    public CashDrawerShift requireOpenShift(Long userId) {
        return shiftRepository
                .findFirstByUserUserIdAndStatusOrderByOpenedAtDesc(userId, "Open")
                .orElseThrow(() -> new BadRequestException("Please start your shift before processing sales."));
    }

    /** Adds a cash amount to the shift's running cash-sales total. Used by POS checkout. */
    @Transactional
    public void addCashSales(CashDrawerShift shift, BigDecimal amount) {
        BigDecimal prevCash = shift.getCashSales() == null ? BigDecimal.ZERO : shift.getCashSales();
        shift.setCashSales(prevCash.add(amount).setScale(2, RoundingMode.HALF_UP));
        shiftRepository.save(shift);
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

    private User resolveUser(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        return userRepository.findActiveByUsernameIgnoreCase(username).orElse(null);
    }
}

package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutHistoryResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutResponse;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.model.MechanicPayout;
import com.jonbrix.inventory.mechanics.repository.MechanicPayoutRepository;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.sales.repository.SoldItemRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Handles mechanic commission payouts: computing a mechanic's total earnings
 * (commission on service sales plus adjustments), viewing the payout history,
 * and recording a new payout. Split out of {@link MechanicService} so the payout
 * rules and the earnings math have a single home.
 */
@Service
@RequiredArgsConstructor
public class MechanicPayoutService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final MechanicRepository mechanicRepository;
    private final MechanicPayoutRepository mechanicPayoutRepository;
    private final SoldItemRepository soldItemRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;
    private final MechanicShareSettings shareSettings;

    /**
     * Returns a mechanic's earnings, total paid out, remaining balance, and full
     * payout history.
     *
     * @param mechanicId the mechanic to report on
     * @return the payout history payload
     */
    @Transactional(readOnly = true)
    public MechanicPayoutHistoryResponse getPayoutHistory(Long mechanicId) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));

        BigDecimal totalEarnings = computeMechanicTotalEarnings(mechanic);
        BigDecimal totalPaidOut = totalPaidOutFor(mechanicId);
        BigDecimal remainingBalance = totalEarnings.subtract(totalPaidOut)
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        List<MechanicPayoutResponse> payouts = mechanicPayoutRepository
                .findByMechanicIdWithProcessor(mechanicId)
                .stream()
                .map(this::toPayoutResponse)
                .toList();

        return MechanicPayoutHistoryResponse.builder()
                .mechanicId(mechanic.getMechanicId())
                .mechanicName(mechanic.getFullName())
                .totalEarnings(totalEarnings)
                .totalPaidOut(totalPaidOut)
                .remainingBalance(remainingBalance)
                .payouts(payouts)
                .build();
    }

    /**
     * Records a payout against a mechanic's remaining balance, rejecting amounts
     * that are non-positive or above the outstanding balance.
     *
     * @param mechanicId    the mechanic being paid
     * @param request       the payout amount and optional notes
     * @param actorUsername the acting user, resolved for the audit log
     * @return the recorded payout
     */
    @Transactional
    public MechanicPayoutResponse recordPayout(
            Long mechanicId,
            MechanicPayoutRequest request,
            String actorUsername
    ) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));

        if (request.getAmount() == null) {
            throw new BadRequestException("Payout amount is required.");
        }
        BigDecimal amount = request.getAmount().setScale(2, RoundingMode.HALF_UP);
        if (amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("Payout amount must be greater than 0.");
        }

        BigDecimal totalEarnings = computeMechanicTotalEarnings(mechanic);
        BigDecimal totalPaidOut = totalPaidOutFor(mechanicId);
        BigDecimal remainingBalance = totalEarnings.subtract(totalPaidOut).setScale(2, RoundingMode.HALF_UP);
        if (remainingBalance.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BadRequestException("No remaining balance available for payout.");
        }
        if (amount.compareTo(remainingBalance) > 0) {
            throw new BadRequestException(
                    "Payout amount exceeds remaining balance of ₱" + remainingBalance.toPlainString() + "."
            );
        }

        String normalizedNotes = "Commission payout";
        if (request.getNotes() != null && !request.getNotes().trim().isEmpty()) {
            normalizedNotes = request.getNotes().trim();
            if (normalizedNotes.length() > 500) {
                throw new BadRequestException("Notes must be at most 500 characters.");
            }
        }

        User actor = resolveActor(actorUsername);

        MechanicPayout payout = MechanicPayout.builder()
                .mechanic(mechanic)
                .amount(amount)
                .processedBy(actor)
                .notes(normalizedNotes)
                .build();

        MechanicPayout saved = mechanicPayoutRepository.save(payout);
        auditRecorder.record(actor, "CREATE", "MechanicPayout", null,
                "Recorded payout of ₱" + amount.toPlainString()
                        + " for mechanic '" + mechanic.getFullName() + "'"
                        + (normalizedNotes != null ? " — " + normalizedNotes : ""));

        return toPayoutResponse(saved);
    }

    /** Total earnings of a mechanic: commission on service sales plus any adjustment. */
    private BigDecimal computeMechanicTotalEarnings(Mechanic mechanic) {
        int mechanicSharePercent = shareSettings.currentPercent();
        BigDecimal totalSales = BigDecimal.ZERO;
        for (SoldItemRepository.MechanicSalesProjection row :
                soldItemRepository.sumSalesByMechanicIds(List.of(mechanic.getMechanicId()))) {
            if (row.getTotalSales() != null) {
                totalSales = row.getTotalSales();
            }
        }
        totalSales = totalSales.setScale(2, RoundingMode.HALF_UP);

        BigDecimal mechanicShare = totalSales
                .multiply(BigDecimal.valueOf(mechanicSharePercent))
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);

        BigDecimal adjustment = mechanic.getEarningsAdjustment() == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : mechanic.getEarningsAdjustment().setScale(2, RoundingMode.HALF_UP);

        return mechanicShare.add(adjustment).setScale(2, RoundingMode.HALF_UP);
    }

    /** Total amount already paid out to a mechanic, scaled to 2 decimals. */
    private BigDecimal totalPaidOutFor(Long mechanicId) {
        BigDecimal totalPaidOut = mechanicPayoutRepository.sumAmountByMechanicId(mechanicId);
        return totalPaidOut == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : totalPaidOut.setScale(2, RoundingMode.HALF_UP);
    }

    /** Maps a payout entity to its API response shape. */
    private MechanicPayoutResponse toPayoutResponse(MechanicPayout payout) {
        String processedByName = payout.getProcessedBy() == null
                ? "System"
                : payout.getProcessedBy().getFullName();
        return MechanicPayoutResponse.builder()
                .payoutId(payout.getPayoutId())
                .mechanicId(payout.getMechanic().getMechanicId())
                .mechanicName(payout.getMechanic().getFullName())
                .amount(payout.getAmount().setScale(2, RoundingMode.HALF_UP))
                .notes(payout.getNotes())
                .processedByName(processedByName)
                .payoutDate(payout.getPayoutDate())
                .build();
    }

    /** Resolves the acting user for the payout record, or null when anonymous. */
    private User resolveActor(String actorUsername) {
        return actorUsername == null
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}

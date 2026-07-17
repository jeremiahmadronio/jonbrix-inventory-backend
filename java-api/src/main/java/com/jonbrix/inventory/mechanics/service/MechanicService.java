package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.mechanics.dto.MechanicListItemResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutHistoryResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicSummaryResponse;
import com.jonbrix.inventory.mechanics.dto.ServiceSplitRequest;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.model.MechanicPayout;
import com.jonbrix.inventory.mechanics.repository.MechanicPayoutRepository;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.sales.repository.SoldItemRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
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
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class MechanicService {

    private static final String COMMISSION_RATE_KEY = "mechanic_commission_rate";
    private static final int DEFAULT_MECHANIC_SHARE_PERCENT = 80;
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final MechanicRepository mechanicRepository;
    private final MechanicPayoutRepository mechanicPayoutRepository;
    private final SoldItemRepository soldItemRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public MechanicSummaryResponse getSummary() {
        int mechanicSharePercent = resolveMechanicSharePercent();
        int storeSharePercent = 100 - mechanicSharePercent;

        BigDecimal totalRevenue = soldItemRepository.sumTotalActiveServiceSales();
        if (totalRevenue == null) {
            totalRevenue = BigDecimal.ZERO;
        }
        totalRevenue = totalRevenue.setScale(2, RoundingMode.HALF_UP);

        BigDecimal mechanicPayouts = totalRevenue
                .multiply(BigDecimal.valueOf(mechanicSharePercent))
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal storeRevenue = totalRevenue.subtract(mechanicPayouts).setScale(2, RoundingMode.HALF_UP);
        long activeCount = mechanicRepository.countActive();

        return MechanicSummaryResponse.builder()
                .totalServiceRevenue(totalRevenue)
                .mechanicPayouts(mechanicPayouts)
                .storeRevenue(storeRevenue)
                .activeMechanics(activeCount)
                .mechanicSharePercent(mechanicSharePercent)
                .storeSharePercent(storeSharePercent)
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<MechanicListItemResponse> listMechanics(
            int page,
            int size,
            boolean includeInactive,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();

        Specification<Mechanic> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));

            if (!includeInactive) {
                predicates.add(cb.equal(root.get("status"), "Active"));
            }

            if (!query.isEmpty()) {
                predicates.add(cb.like(cb.lower(root.get("fullName")), "%" + query + "%"));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.asc("fullName"))
        );

        Page<Mechanic> result = mechanicRepository.findAll(spec, pageable);
        List<Mechanic> mechanics = result.getContent();

        Map<Long, BigDecimal> salesByMechanic = new HashMap<>();
        Map<Long, BigDecimal> paidOutByMechanic = new HashMap<>();
        if (!mechanics.isEmpty()) {
            List<Long> ids = mechanics.stream().map(Mechanic::getMechanicId).toList();
            for (SoldItemRepository.MechanicSalesProjection row : soldItemRepository.sumSalesByMechanicIds(ids)) {
                salesByMechanic.put(row.getMechanicId(), row.getTotalSales());
            }
            for (MechanicPayoutRepository.MechanicPayoutSumProjection row : mechanicPayoutRepository.sumAmountByMechanicIds(ids)) {
                paidOutByMechanic.put(row.getMechanicId(), row.getTotalPaidOut());
            }
        }

        int mechanicSharePercent = resolveMechanicSharePercent();
        List<MechanicListItemResponse> items = mechanics.isEmpty()
                ? Collections.emptyList()
                : mechanics.stream().map(m -> toListItem(m, salesByMechanic, paidOutByMechanic, mechanicSharePercent)).toList();

        return PagedResponse.<MechanicListItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public MechanicListItemResponse createMechanic(MechanicRequest request, String actorUsername) {
        String normalizedName = normalizeName(request.getFullName());
        String normalizedStatus = normalizeStatus(request.getStatus());

        if (mechanicRepository.existsActiveByFullNameIgnoreCase(normalizedName)) {
            throw new BadRequestException("A mechanic with this name already exists.");
        }

        Mechanic mechanic = Mechanic.builder()
                .fullName(normalizedName)
                .status(normalizedStatus)
                .earningsAdjustment(BigDecimal.ZERO)
                .build();

        Mechanic saved = mechanicRepository.save(mechanic);
        recordAudit(actorUsername, "CREATE", "Mechanic",
                "Added mechanic '" + saved.getFullName() + "' (" + saved.getStatus() + ")");

        return toListItem(saved, Collections.emptyMap(), Collections.emptyMap(), resolveMechanicSharePercent());
    }

    @Transactional
    public MechanicListItemResponse updateMechanic(Long mechanicId, MechanicRequest request, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));

        String normalizedName = normalizeName(request.getFullName());
        String normalizedStatus = normalizeStatus(request.getStatus());

        if (mechanicRepository.existsOtherActiveByFullNameIgnoreCase(normalizedName, mechanicId)) {
            throw new BadRequestException("Another mechanic with this name already exists.");
        }

        mechanic.setFullName(normalizedName);
        mechanic.setStatus(normalizedStatus);
        Mechanic saved = mechanicRepository.save(mechanic);

        recordAudit(actorUsername, "UPDATE", "Mechanic",
                "Updated mechanic '" + saved.getFullName() + "' (" + saved.getStatus() + ")");

        Map<Long, BigDecimal> salesByMechanic = new HashMap<>();
        for (SoldItemRepository.MechanicSalesProjection row : soldItemRepository.sumSalesByMechanicIds(List.of(mechanicId))) {
            salesByMechanic.put(row.getMechanicId(), row.getTotalSales());
        }
        Map<Long, BigDecimal> paidOutByMechanic = new HashMap<>();
        for (MechanicPayoutRepository.MechanicPayoutSumProjection row : mechanicPayoutRepository.sumAmountByMechanicIds(List.of(mechanicId))) {
            paidOutByMechanic.put(row.getMechanicId(), row.getTotalPaidOut());
        }

        return toListItem(saved, salesByMechanic, paidOutByMechanic, resolveMechanicSharePercent());
    }

    @Transactional
    public void archiveMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));
        mechanic.setStatus("Archived");
        mechanicRepository.save(mechanic);

        recordAudit(actorUsername, "ARCHIVE", "Mechanic",
                "Archived mechanic '" + mechanic.getFullName() + "'");
    }

    @Transactional
    public void trashMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));
        mechanic.setDeletedAt(OffsetDateTime.now());
        mechanicRepository.save(mechanic);

        recordAudit(actorUsername, "DELETE", "Mechanic",
                "Moved mechanic '" + mechanic.getFullName() + "' to trash");
    }

    @Transactional
    public MechanicSummaryResponse updateServiceSplit(ServiceSplitRequest request, String actorUsername) {
        int share = request.getMechanicSharePercent();
        if (share < 0 || share > 100) {
            throw new BadRequestException("Mechanic share percentage must be between 0 and 100.");
        }

        SystemSetting setting = systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .orElseGet(() -> SystemSetting.builder()
                        .settingKey(COMMISSION_RATE_KEY)
                        .description("Percentage of service revenue allocated to the assigned mechanic.")
                        .build());
        setting.setSettingValue(String.valueOf(share));
        systemSettingRepository.save(setting);

        recordAudit(actorUsername, "UPDATE", "SystemSetting",
                "Updated service revenue split to " + share + "% mechanic / " + (100 - share) + "% store");

        return getSummary();
    }

    @Transactional(readOnly = true)
    public MechanicPayoutHistoryResponse getPayoutHistory(Long mechanicId) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));

        BigDecimal totalEarnings = computeMechanicTotalEarnings(mechanic);
        BigDecimal totalPaidOut = mechanicPayoutRepository.sumAmountByMechanicId(mechanicId);
        if (totalPaidOut == null) {
            totalPaidOut = BigDecimal.ZERO;
        }
        totalPaidOut = totalPaidOut.setScale(2, RoundingMode.HALF_UP);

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
        BigDecimal totalPaidOut = mechanicPayoutRepository.sumAmountByMechanicId(mechanicId);
        if (totalPaidOut == null) {
            totalPaidOut = BigDecimal.ZERO;
        }
        totalPaidOut = totalPaidOut.setScale(2, RoundingMode.HALF_UP);

        BigDecimal remainingBalance = totalEarnings.subtract(totalPaidOut)
                .setScale(2, RoundingMode.HALF_UP);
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

        User actor = actorUsername == null
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);

        MechanicPayout payout = MechanicPayout.builder()
                .mechanic(mechanic)
                .amount(amount)
                .processedBy(actor)
                .notes(normalizedNotes)
                .build();

        MechanicPayout saved = mechanicPayoutRepository.save(payout);
        recordAudit(actorUsername, "CREATE", "MechanicPayout",
                "Recorded payout of ₱" + amount.toPlainString()
                        + " for mechanic '" + mechanic.getFullName() + "'"
                        + (normalizedNotes != null ? " — " + normalizedNotes : ""));

        return toPayoutResponse(saved);
    }

    private BigDecimal computeMechanicTotalEarnings(Mechanic mechanic) {
        int mechanicSharePercent = resolveMechanicSharePercent();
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

    private MechanicListItemResponse toListItem(
            Mechanic mechanic,
            Map<Long, BigDecimal> salesByMechanic,
            Map<Long, BigDecimal> paidOutByMechanic,
            int mechanicSharePercent
    ) {
        BigDecimal totalSales = salesByMechanic
                .getOrDefault(mechanic.getMechanicId(), BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal mechanicShare = totalSales
                .multiply(BigDecimal.valueOf(mechanicSharePercent))
                .divide(HUNDRED, 2, RoundingMode.HALF_UP);
        BigDecimal storeShare = totalSales.subtract(mechanicShare).setScale(2, RoundingMode.HALF_UP);

        BigDecimal adjustment = mechanic.getEarningsAdjustment() == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : mechanic.getEarningsAdjustment().setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalEarnings = mechanicShare.add(adjustment).setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalPaidOut = paidOutByMechanic
                .getOrDefault(mechanic.getMechanicId(), BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal remainingBalance = totalEarnings.subtract(totalPaidOut)
                .max(BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);

        return MechanicListItemResponse.builder()
                .mechanicId(mechanic.getMechanicId())
                .fullName(mechanic.getFullName())
                .totalSales(totalSales)
                .mechanicShare(mechanicShare)
                .storeShare(storeShare)
                .adjustment(adjustment)
                .totalEarnings(totalEarnings)
                .totalPaidOut(totalPaidOut)
                .remainingBalance(remainingBalance)
                .status(mechanic.getStatus())
                .build();
    }

    private int resolveMechanicSharePercent() {
        return systemSettingRepository.findById(COMMISSION_RATE_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        int parsed = Integer.parseInt(val.trim());
                        return Math.min(100, Math.max(0, parsed));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_MECHANIC_SHARE_PERCENT;
                    }
                })
                .orElse(DEFAULT_MECHANIC_SHARE_PERCENT);
    }

    private String normalizeName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new BadRequestException("Mechanic name is required.");
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > 80) {
            throw new BadRequestException("Mechanic name must be at most 80 characters.");
        }
        return trimmed;
    }

    private String normalizeStatus(String raw) {
        if (raw == null) {
            return "Active";
        }
        String trimmed = raw.trim();
        if ("Active".equalsIgnoreCase(trimmed)) {
            return "Active";
        }
        if ("Inactive".equalsIgnoreCase(trimmed)) {
            return "Inactive";
        }
        throw new BadRequestException("Status must be either Active or Inactive.");
    }

    private void recordAudit(String username, String action, String entityType, String details) {
        User actor = username == null ? null : userRepository.findActiveByUsernameIgnoreCase(username).orElse(null);
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType(entityType)
                .details(details)
                .build());
    }
}

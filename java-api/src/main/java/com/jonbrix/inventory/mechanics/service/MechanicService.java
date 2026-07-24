package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.mechanics.dto.MechanicListItemResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicSummaryResponse;
import com.jonbrix.inventory.mechanics.dto.ServiceSplitRequest;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicPayoutRepository;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.sales.repository.SoldItemRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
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

/**
 * Manages mechanics and the service revenue split: the summary KPI card, the
 * paginated listing with per-mechanic earnings, mechanic create/update/archive/
 * trash, and the mechanic/store split setting. Commission payouts live in
 * {@link MechanicPayoutService}.
 */
@Service
@RequiredArgsConstructor
public class MechanicService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final MechanicRepository mechanicRepository;
    private final MechanicPayoutRepository mechanicPayoutRepository;
    private final SoldItemRepository soldItemRepository;
    private final AuditRecorder auditRecorder;
    private final MechanicShareSettings shareSettings;

    /** Returns the mechanics summary: service revenue split between store and mechanics. */
    @Transactional(readOnly = true)
    public MechanicSummaryResponse getSummary() {
        int mechanicSharePercent = shareSettings.currentPercent();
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

    /** Lists mechanics with optional status/search filters, each with its sales and earnings figures. */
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

        int mechanicSharePercent = shareSettings.currentPercent();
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

    /** Creates a new mechanic after validating name uniqueness. */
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
        auditRecorder.recordByActor(actorUsername, "CREATE", "Mechanic", null,
                "Added mechanic '" + saved.getFullName() + "' (" + saved.getStatus() + ")");

        return toListItem(saved, Collections.emptyMap(), Collections.emptyMap(), shareSettings.currentPercent());
    }

    /** Updates an existing mechanic's name and status. */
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

        auditRecorder.recordByActor(actorUsername, "UPDATE", "Mechanic", null,
                "Updated mechanic '" + saved.getFullName() + "' (" + saved.getStatus() + ")");

        Map<Long, BigDecimal> salesByMechanic = new HashMap<>();
        for (SoldItemRepository.MechanicSalesProjection row : soldItemRepository.sumSalesByMechanicIds(List.of(mechanicId))) {
            salesByMechanic.put(row.getMechanicId(), row.getTotalSales());
        }
        Map<Long, BigDecimal> paidOutByMechanic = new HashMap<>();
        for (MechanicPayoutRepository.MechanicPayoutSumProjection row : mechanicPayoutRepository.sumAmountByMechanicIds(List.of(mechanicId))) {
            paidOutByMechanic.put(row.getMechanicId(), row.getTotalPaidOut());
        }

        return toListItem(saved, salesByMechanic, paidOutByMechanic, shareSettings.currentPercent());
    }

    /** Moves a mechanic to the Archived state. */
    @Transactional
    public void archiveMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));
        mechanic.setStatus("Archived");
        mechanicRepository.save(mechanic);

        auditRecorder.recordByActor(actorUsername, "ARCHIVE", "Mechanic", null,
                "Archived mechanic '" + mechanic.getFullName() + "'");
    }

    /** Moves a mechanic to Trash (soft delete). */
    @Transactional
    public void trashMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findActiveById(mechanicId)
                .orElseThrow(() -> new ResourceNotFoundException("Mechanic not found."));
        mechanic.setDeletedAt(OffsetDateTime.now());
        mechanicRepository.save(mechanic);

        auditRecorder.recordByActor(actorUsername, "DELETE", "Mechanic", null,
                "Moved mechanic '" + mechanic.getFullName() + "' to trash");
    }

    /** Updates the mechanic/store revenue split and returns the refreshed summary. */
    @Transactional
    public MechanicSummaryResponse updateServiceSplit(ServiceSplitRequest request, String actorUsername) {
        int share = request.getMechanicSharePercent();
        if (share < 0 || share > 100) {
            throw new BadRequestException("Mechanic share percentage must be between 0 and 100.");
        }

        shareSettings.updatePercent(share);

        auditRecorder.recordByActor(actorUsername, "UPDATE", "SystemSetting", null,
                "Updated service revenue split to " + share + "% mechanic / " + (100 - share) + "% store");

        return getSummary();
    }

    /** Maps a mechanic and its pre-computed sales/payout maps to the list item payload. */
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

    /** Validates and trims a mechanic name. */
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

    /** Normalises a status to Active/Inactive, defaulting to Active when blank. */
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
}

package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedSupplierReturnItemResponse;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Archive lifecycle for supplier returns.
 */
@Service
@RequiredArgsConstructor
public class SupplierReturnArchiveService {

    private final SupplierReturnRepository supplierReturnRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedSupplierReturnItemResponse> listArchivedSupplierReturns(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = support.normalizeStage(stage);
        int safePage = ArchiveSupport.safePage(page);
        int safeSize = ArchiveSupport.safeSize(size);
        String query = ArchiveSupport.query(search);
        int retentionDays = support.readRetentionDays();

        List<SupplierReturn> raw = "Archived".equals(normalizedStage)
                ? supplierReturnRepository.findAllArchivedWithRelations()
                : supplierReturnRepository.findAllDeletedWithRelations();

        List<SupplierReturn> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> {
                            String code = formatSupplierReturnCode(r.getReturnId());
                            String supplierName = r.getSupplier() != null ? r.getSupplier().getSupplierName() : null;
                            return support.containsIgnoreCase(code, query)
                                    || support.containsIgnoreCase(supplierName, query)
                                    || support.containsIgnoreCase(r.getReason(), query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedSupplierReturnItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedSupplierReturnResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return ArchiveSupport.paged(items, totalItems, safePage, safeSize);
    }

    @Transactional
    public void restoreSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted supplier return not found."));

        if (!"Archived".equals(sr.getStatus()) && !"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Supplier return is already active.");
        }

        String restoredStatus;
        if (sr.getPreviousStatus() != null
                && !sr.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(sr.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(sr.getPreviousStatus())) {
            restoredStatus = sr.getPreviousStatus();
        } else if (sr.getResolvedAt() != null) {
            restoredStatus = "Approved";
        } else {
            restoredStatus = "Pending";
        }

        sr.setStatus(restoredStatus);
        sr.setPreviousStatus(null);
        sr.setDeletedAt(null);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_SUPPLIER_RETURN",
                "supplier_return",
                returnId,
                "Restored supplier return " + code + " as " + restoredStatus
        );
    }

    @Transactional
    public void moveSupplierReturnToTrash(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived supplier return not found."));

        if ("Deleted".equals(sr.getStatus()) || sr.getDeletedAt() != null) {
            throw new BadRequestException("Supplier return is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Deleted");
        sr.setDeletedAt(OffsetDateTime.now());
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_SUPPLIER_RETURN",
                "supplier_return",
                returnId,
                "Moved supplier return to Deleted Folder: " + code
        );
    }

    @Transactional
    public void moveSupplierReturnToArchive(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier return not found."));

        if (!"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        sr.setStatus("Archived");
        sr.setDeletedAt(null);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_SUPPLIER_RETURN",
                "supplier_return",
                returnId,
                "Moved supplier return from Deleted Folder to Archive: " + code
        );
    }

    @Transactional
    public void permanentDeleteSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier return not found."));

        if (!"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (sr.getDeletedAt() == null) {
            sr.setDeletedAt(now);
        }
        sr.setStatus("Deleted");
        sr.setPurgedAt(now);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_SUPPLIER_RETURN",
                "supplier_return",
                returnId,
                "Permanently deleted supplier return: " + code
        );
    }

    private ArchivedSupplierReturnItemResponse toArchivedSupplierReturnResponse(
            SupplierReturn r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        int totalItems = 0;
        if (r.getItems() != null) {
            for (SupplierReturnItem item : r.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        return ArchivedSupplierReturnItemResponse.builder()
                .returnId(r.getReturnId())
                .returnCode(formatSupplierReturnCode(r.getReturnId()))
                .supplierName(r.getSupplier() != null ? r.getSupplier().getSupplierName() : "—")
                .totalItems(totalItems)
                .reason(r.getReason())
                .status(r.getStatus())
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }

    private String formatSupplierReturnCode(Long returnId) {
        return String.format("SR-%06d", returnId);
    }
}

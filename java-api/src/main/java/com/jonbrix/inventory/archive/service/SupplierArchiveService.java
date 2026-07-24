package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedSupplierItemResponse;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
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
 * Archive lifecycle for suppliers.
 */
@Service
@RequiredArgsConstructor
public class SupplierArchiveService {

    private final SupplierRepository supplierRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedSupplierItemResponse> listArchivedSuppliers(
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

        List<Supplier> raw = "Archived".equals(normalizedStage)
                ? supplierRepository.findAllArchived()
                : supplierRepository.findAllDeleted();

        List<Supplier> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(s -> support.containsIgnoreCase(s.getSupplierName(), query)
                                || support.containsIgnoreCase(s.getEmail(), query)
                                || support.containsIgnoreCase(s.getContactNumber(), query)
                                || support.containsIgnoreCase(s.getAddress(), query))
                        .toList();

        long totalItems = filtered.size();
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedSupplierItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(s -> toArchivedSupplierResponse(s, normalizedStage, retentionDays, now))
                .toList();

        return ArchiveSupport.paged(items, totalItems, safePage, safeSize);
    }

    @Transactional
    public void restoreSupplier(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted supplier not found."));

        if (!"Archived".equals(supplier.getStatus()) && !"Deleted".equals(supplier.getStatus())) {
            throw new BadRequestException("Supplier is already active.");
        }

        supplier.setStatus("Active");
        supplier.setDeletedAt(null);
        supplierRepository.save(supplier);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_SUPPLIER",
                "supplier",
                supplierId,
                "Restored supplier to active: " + supplier.getSupplierName()
        );
    }

    @Transactional
    public void moveSupplierToTrash(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived supplier not found."));

        if (!"Archived".equals(supplier.getStatus()) && !"Active".equals(supplier.getStatus())) {
            throw new BadRequestException("Supplier is already in the Deleted Folder.");
        }

        supplier.setStatus("Deleted");
        supplier.setDeletedAt(OffsetDateTime.now());
        supplierRepository.save(supplier);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_SUPPLIER",
                "supplier",
                supplierId,
                "Moved supplier to Deleted Folder: " + supplier.getSupplierName()
        );
    }

    @Transactional
    public void moveSupplierToArchive(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier not found."));

        if (!"Deleted".equals(supplier.getStatus()) && supplier.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        supplier.setStatus("Archived");
        supplier.setDeletedAt(null);
        supplierRepository.save(supplier);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_SUPPLIER",
                "supplier",
                supplierId,
                "Moved supplier from Deleted Folder to Archive: " + supplier.getSupplierName()
        );
    }

    @Transactional
    public void permanentDeleteSupplier(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier not found."));

        if (!"Deleted".equals(supplier.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (supplier.getDeletedAt() == null) {
            supplier.setDeletedAt(now);
        }
        supplier.setPurgedAt(now);
        supplierRepository.save(supplier);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_SUPPLIER",
                "supplier",
                supplierId,
                "Permanently deleted supplier: " + supplier.getSupplierName()
        );
    }

    private ArchivedSupplierItemResponse toArchivedSupplierResponse(
            Supplier s,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = s.getDeletedAt() != null ? s.getDeletedAt() : s.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedSupplierItemResponse.builder()
                .supplierId(s.getSupplierId())
                .supplierName(s.getSupplierName())
                .contactNumber(s.getContactNumber())
                .email(s.getEmail())
                .address(s.getAddress())
                .status(s.getStatus())
                .createdAt(s.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}

package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedCustomerReturnItemResponse;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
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
 * Archive lifecycle for customer returns.
 */
@Service
@RequiredArgsConstructor
public class CustomerReturnArchiveService {

    private final CustomerReturnRepository customerReturnRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedCustomerReturnItemResponse> listArchivedCustomerReturns(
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

        List<CustomerReturn> raw = "Archived".equals(normalizedStage)
                ? customerReturnRepository.findAllArchivedWithRelations()
                : customerReturnRepository.findAllDeletedWithRelations();

        List<CustomerReturn> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> {
                            String invoiceNumber = r.getSale() != null
                                    ? String.format("INV-%06d", r.getSale().getInvoiceId())
                                    : null;
                            return support.containsIgnoreCase(r.getRmaNumber(), query)
                                    || support.containsIgnoreCase(invoiceNumber, query)
                                    || support.containsIgnoreCase(r.getReturnType(), query)
                                    || support.containsIgnoreCase(r.getReason(), query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedCustomerReturnItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedCustomerReturnResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return ArchiveSupport.paged(items, totalItems, safePage, safeSize);
    }

    @Transactional
    public void restoreCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted customer return not found."));

        if (!"Archived".equals(cr.getStatus()) && !"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Customer return is already active.");
        }

        String restoredStatus;
        if (cr.getPreviousStatus() != null
                && !cr.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(cr.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(cr.getPreviousStatus())) {
            restoredStatus = cr.getPreviousStatus();
        } else if (stockEventRepository.existsByReferenceTypeAndReferenceId("CUSTOMER_RETURN", cr.getRmaNumber())
                || stockEventRepository.existsByReferenceTypeAndReferenceId("CUSTOMER_EXCHANGE", cr.getRmaNumber())) {
            restoredStatus = "Approved";
        } else {
            restoredStatus = "Pending";
        }

        cr.setStatus(restoredStatus);
        cr.setPreviousStatus(null);
        cr.setDeletedAt(null);
        customerReturnRepository.save(cr);

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_CUSTOMER_RETURN",
                "customer_return",
                returnId,
                "Restored customer return " + cr.getRmaNumber() + " as " + restoredStatus
        );
    }

    @Transactional
    public void moveCustomerReturnToTrash(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived customer return not found."));

        if ("Deleted".equals(cr.getStatus()) || cr.getDeletedAt() != null) {
            throw new BadRequestException("Customer return is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(cr.getStatus())) {
            cr.setPreviousStatus(cr.getStatus());
        }
        cr.setStatus("Deleted");
        cr.setDeletedAt(OffsetDateTime.now());
        customerReturnRepository.save(cr);

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_CUSTOMER_RETURN",
                "customer_return",
                returnId,
                "Moved customer return to Deleted Folder: " + cr.getRmaNumber()
        );
    }

    @Transactional
    public void moveCustomerReturnToArchive(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted customer return not found."));

        if (!"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        cr.setStatus("Archived");
        cr.setDeletedAt(null);
        customerReturnRepository.save(cr);

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_CUSTOMER_RETURN",
                "customer_return",
                returnId,
                "Moved customer return from Deleted Folder to Archive: " + cr.getRmaNumber()
        );
    }

    @Transactional
    public void permanentDeleteCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted customer return not found."));

        if (!"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (cr.getDeletedAt() == null) {
            cr.setDeletedAt(now);
        }
        cr.setStatus("Deleted");
        cr.setPurgedAt(now);
        customerReturnRepository.save(cr);

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_CUSTOMER_RETURN",
                "customer_return",
                returnId,
                "Permanently deleted customer return: " + cr.getRmaNumber()
        );
    }

    private ArchivedCustomerReturnItemResponse toArchivedCustomerReturnResponse(
            CustomerReturn r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        int totalItems = 0;
        if (r.getItems() != null) {
            for (CustomerReturnItem item : r.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        String invoiceNumber = r.getSale() != null
                ? String.format("INV-%06d", r.getSale().getInvoiceId())
                : "—";

        return ArchivedCustomerReturnItemResponse.builder()
                .returnId(r.getReturnId())
                .rmaNumber(r.getRmaNumber())
                .invoiceNumber(invoiceNumber)
                .returnType(r.getReturnType())
                .totalItems(totalItems)
                .refundAmount(r.getRefundAmount())
                .status(r.getStatus())
                .returnDate(r.getReturnDate())
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}

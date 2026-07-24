package com.jonbrix.inventory.returns.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.returns.dto.CreateSupplierReturnRequest;
import com.jonbrix.inventory.returns.dto.SupplierReturnDetailsResponse;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Handles supplier-return lifecycle: creating a return of stock back to a
 * supplier, approving (which deducts inventory) / rejecting it, and the
 * archive / trash transitions. Audit entries are written through the shared
 * {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class SupplierReturnService {

    private final SupplierReturnRepository supplierReturnRepository;
    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;

    /** Loads a supplier return with its supplier, approver and items for display. */
    @Transactional(readOnly = true)
    public SupplierReturnDetailsResponse getSupplierReturnDetails(Long returnId) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        return toSupplierReturnDetails(sr);
    }

    /** Creates a Pending supplier return after validating supplier, products and stock. */
    @Transactional
    public SupplierReturnDetailsResponse createSupplierReturn(
            CreateSupplierReturnRequest request,
            String actorUsername
    ) {
        Supplier supplier = supplierRepository.findById(request.getSupplierId())
                .filter(s -> s.getDeletedAt() == null
                        && s.getPurgedAt() == null
                        && !"Archived".equalsIgnoreCase(s.getStatus()))
                .orElseThrow(() -> new ResourceNotFoundException("Selected supplier not found."));

        boolean bypassInventory = Boolean.TRUE.equals(request.getBypassInventory());
        SupplierReturn sr = SupplierReturn.builder()
                .supplier(supplier)
                .status("Pending")
                .reason(request.getReason().trim())
                .bypassInventory(bypassInventory)
                .build();

        Set<Long> seenProducts = new HashSet<>();
        for (CreateSupplierReturnRequest.ItemRequest itemReq : request.getItems()) {
            if (!seenProducts.add(itemReq.getProductId())) {
                throw new BadRequestException("Duplicate product detected in return items.");
            }

            Product product = productRepository.findActiveByIdWithRelations(itemReq.getProductId())
                    .filter(p -> !"Archived".equalsIgnoreCase(p.getStatus()))
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Product #" + itemReq.getProductId() + " not found."
                    ));

            if (Boolean.TRUE.equals(product.getIsService())) {
                throw new BadRequestException("Services cannot be returned to supplier.");
            }
            if (product.getSupplier() != null
                    && !product.getSupplier().getSupplierId().equals(supplier.getSupplierId())) {
                throw new BadRequestException(
                        "'" + product.getProductName() + "' does not belong to supplier '"
                                + supplier.getSupplierName() + "'."
                );
            }

            if (!bypassInventory) {
                int currentStock = inventoryRepository.findByProductProductId(product.getProductId())
                        .map(Inventory::getQuantity)
                        .orElse(0);
                if (itemReq.getQuantity() > currentStock) {
                    throw new BadRequestException(
                            "Return quantity for '" + product.getProductName()
                                    + "' exceeds current stock (" + currentStock + ")."
                    );
                }
            }

            sr.getItems().add(SupplierReturnItem.builder()
                    .supplierReturn(sr)
                    .product(product)
                    .quantity(itemReq.getQuantity())
                    .build());
        }

        SupplierReturn saved = supplierReturnRepository.save(sr);
        auditRecorder.recordByActor(actorUsername, "CREATE_SUPPLIER_RETURN", "supplier_return",
                saved.getReturnId(),
                "Created supplier return " + formatSrCode(saved.getReturnId())
                        + " for " + supplier.getSupplierName());

        return toSupplierReturnDetails(saved);
    }

    /** Approves a Pending supplier return and deducts the returned stock. */
    @Transactional
    public SupplierReturnDetailsResponse approveSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));

        if (!"Pending".equalsIgnoreCase(sr.getStatus())) {
            throw new BadRequestException("Only Pending supplier returns can be approved.");
        }

        User actor = resolveActor(actorUsername);
        boolean bypass = Boolean.TRUE.equals(sr.getBypassInventory());

        if (!bypass) {
            for (SupplierReturnItem item : sr.getItems()) {
                Inventory inv = inventoryRepository.findByProductProductId(item.getProduct().getProductId())
                        .orElseThrow(() -> new BadRequestException(
                                "Inventory record missing for '" + item.getProduct().getProductName() + "'."
                        ));
                if (item.getQuantity() > inv.getQuantity()) {
                    throw new BadRequestException(
                            "Cannot deduct " + item.getQuantity() + " from '"
                                    + item.getProduct().getProductName()
                                    + "' (current stock: " + inv.getQuantity() + ")."
                    );
                }

                int qtyBefore = inv.getQuantity();
                int actualBefore = inv.getActual();
                int qtyAfter = qtyBefore - item.getQuantity();
                inv.setQuantity(qtyAfter);
                inv.setActual(qtyAfter);
                Inventory savedInv = inventoryRepository.save(inv);

                stockEventRepository.save(InventoryStockEvent.builder()
                        .inventory(savedInv)
                        .eventType("SUPPLIER_RETURN")
                        .quantityBefore(qtyBefore)
                        .quantityAfter(qtyAfter)
                        .actualBefore(actualBefore)
                        .actualAfter(qtyAfter)
                        .referenceType("SUPPLIER_RETURN")
                        .referenceId(formatSrCode(sr.getReturnId()))
                        .reason("Returned to " + sr.getSupplier().getSupplierName() + ": " + sr.getReason())
                        .createdBy(actor)
                        .build());
            }
        }

        sr.setStatus("Approved");
        sr.setApprovedBy(actor);
        sr.setResolvedAt(OffsetDateTime.now());
        SupplierReturn saved = supplierReturnRepository.save(sr);

        auditRecorder.record(actor, "APPROVE_SUPPLIER_RETURN", "supplier_return", returnId,
                "Approved supplier return " + formatSrCode(returnId));

        return toSupplierReturnDetails(saved);
    }

    /** Rejects a Pending supplier return without touching inventory. */
    @Transactional
    public SupplierReturnDetailsResponse rejectSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));

        if (!"Pending".equalsIgnoreCase(sr.getStatus())) {
            throw new BadRequestException("Only Pending supplier returns can be rejected.");
        }

        User actor = resolveActor(actorUsername);
        sr.setStatus("Rejected");
        sr.setApprovedBy(actor);
        sr.setResolvedAt(OffsetDateTime.now());
        SupplierReturn saved = supplierReturnRepository.save(sr);

        auditRecorder.record(actor, "REJECT_SUPPLIER_RETURN", "supplier_return", returnId,
                "Rejected supplier return " + formatSrCode(returnId));

        return toSupplierReturnDetails(saved);
    }

    /** Archives a supplier return, preserving its previous status. */
    @Transactional
    public void archiveSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        if (!"Archived".equalsIgnoreCase(sr.getStatus())
                && !"Deleted".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Archived");
        supplierReturnRepository.save(sr);
        auditRecorder.recordByActor(actorUsername, "ARCHIVE_SUPPLIER_RETURN", "supplier_return",
                returnId, "Archived supplier return " + formatSrCode(returnId));
    }

    /** Soft-deletes a supplier return into the trash. */
    @Transactional
    public void moveSupplierReturnToTrash(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findActiveByIdWithRelations(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier return not found."));
        if (!"Archived".equalsIgnoreCase(sr.getStatus())
                && !"Deleted".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Deleted");
        sr.setDeletedAt(OffsetDateTime.now());
        supplierReturnRepository.save(sr);
        auditRecorder.recordByActor(actorUsername, "TRASH_SUPPLIER_RETURN", "supplier_return",
                returnId, "Moved supplier return to trash: " + formatSrCode(returnId));
    }

    private String formatSrCode(Long returnId) {
        return String.format("SR-%06d", returnId);
    }

    private SupplierReturnDetailsResponse toSupplierReturnDetails(SupplierReturn sr) {
        int totalItems = 0;
        List<SupplierReturnDetailsResponse.ItemDto> items = new ArrayList<>();
        for (SupplierReturnItem item : sr.getItems()) {
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            totalItems += qty;
            items.add(SupplierReturnDetailsResponse.ItemDto.builder()
                    .itemId(item.getItemId())
                    .productId(item.getProduct().getProductId())
                    .sku(item.getProduct().getSku())
                    .productName(item.getProduct().getProductName())
                    .unitOfMeasurement(item.getProduct().getUnitOfMeasurement())
                    .quantity(qty)
                    .build());
        }

        return SupplierReturnDetailsResponse.builder()
                .returnId(sr.getReturnId())
                .returnCode(formatSrCode(sr.getReturnId()))
                .supplierId(sr.getSupplier().getSupplierId())
                .supplierName(sr.getSupplier().getSupplierName())
                .status(sr.getStatus())
                .reason(sr.getReason())
                .bypassInventory(Boolean.TRUE.equals(sr.getBypassInventory()))
                .approvedByName(sr.getApprovedBy() != null ? sr.getApprovedBy().getFullName() : null)
                .createdAt(sr.getCreatedAt())
                .resolvedAt(sr.getResolvedAt())
                .totalItems(totalItems)
                .items(items)
                .build();
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}

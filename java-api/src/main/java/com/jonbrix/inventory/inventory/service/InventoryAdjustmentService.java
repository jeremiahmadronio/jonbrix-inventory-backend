package com.jonbrix.inventory.inventory.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.inventory.dto.InventoryAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryBulkAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.model.InventoryStockEvent;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies manual stock adjustments to inventory rows, both single and bulk:
 * validates the requested change, updates the quantities, records a stock event
 * for the audit trail, and writes the audit-log entry. Split out of
 * {@link InventoryService} so the adjustment rules have a single home.
 */
@Service
@RequiredArgsConstructor
public class InventoryAdjustmentService {

    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final UserRepository userRepository;
    private final AuditRecorder auditRecorder;
    private final InventoryMapper inventoryMapper;
    private final NotificationService notificationService;

    /**
     * Applies a single manual adjustment: restock, deduct, physical recount, or a
     * reorder-level-only change.
     *
     * @param inventoryId   the inventory row to adjust
     * @param request       the adjustment type, quantity, new reorder level, and reason
     * @param actorUsername the acting user, resolved for the stock event and audit log
     * @return the updated inventory item
     */
    @Transactional
    public InventoryItemResponse adjustInventory(
            Long inventoryId,
            InventoryAdjustRequest request,
            String actorUsername
    ) {
        Inventory inv = inventoryRepository.findActiveByIdWithRelations(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Inventory item not found."));

        String type = request.getAdjustmentType() == null || request.getAdjustmentType().isBlank()
                ? "NONE"
                : request.getAdjustmentType().trim().toUpperCase();

        int qtyBefore = inv.getQuantity();
        int actualBefore = inv.getActual();
        int reorderBefore = inv.getReorderLevel();
        int newReorderLevel = request.getReorderLevel();
        String trimmedReason = request.getReason() == null ? "" : request.getReason().trim();

        int qtyAfter = qtyBefore;
        int actualAfter = actualBefore;
        String eventType = null;

        switch (type) {
            case "NONE" -> {
                // Only updating reorder level
            }
            case "RESTOCK" -> {
                int addQty = request.getQuantity() == null ? 0 : request.getQuantity();
                if (addQty <= 0) {
                    throw new BadRequestException("Restock quantity must be greater than 0.");
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for adjustment is required.");
                }
                qtyAfter = qtyBefore + addQty;
                actualAfter = qtyAfter;
                inv.setExpected(inv.getExpected() + addQty);
                eventType = "RESTOCK";
            }
            case "DEDUCT" -> {
                int deductQty = request.getQuantity() == null ? 0 : request.getQuantity();
                if (deductQty <= 0) {
                    throw new BadRequestException("Quantity to deduct must be greater than 0.");
                }
                if (deductQty > qtyBefore) {
                    throw new BadRequestException(
                            "Quantity to deduct cannot exceed current stock (" + qtyBefore + ")."
                    );
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for adjustment is required.");
                }
                qtyAfter = qtyBefore - deductQty;
                actualAfter = qtyAfter;
                eventType = "DEDUCT";
            }
            case "SET_ACTUAL" -> {
                if (request.getQuantity() == null || request.getQuantity() < 0) {
                    throw new BadRequestException("Physical count must be 0 or greater.");
                }
                if (trimmedReason.isEmpty()) {
                    throw new BadRequestException("Reason for physical recount is required.");
                }
                qtyAfter = request.getQuantity();
                actualAfter = qtyAfter;
                eventType = "PHYSICAL_COUNT";
            }
            default -> throw new BadRequestException("Invalid adjustment type: " + type);
        }

        boolean stockChanged = qtyAfter != qtyBefore || actualAfter != actualBefore;
        boolean reorderChanged = newReorderLevel != reorderBefore;

        if (!stockChanged && !reorderChanged) {
            return inventoryMapper.toItemResponse(inv);
        }

        inv.setQuantity(qtyAfter);
        inv.setActual(actualAfter);
        inv.setReorderLevel(newReorderLevel);
        Inventory saved = inventoryRepository.save(inv);

        User actor = resolveActor(actorUsername);

        if (stockChanged && eventType != null) {
            recordStockEvent(saved, eventType, qtyBefore, qtyAfter, actualBefore, actualAfter,
                    "MANUAL_ADJUSTMENT", trimmedReason, actor);
        } else if (reorderChanged) {
            recordStockEvent(saved, "REORDER_LEVEL", qtyBefore, qtyAfter, actualBefore, actualAfter,
                    "REORDER_LEVEL",
                    "Updated reorder level from " + reorderBefore + " to " + newReorderLevel, actor);
        }

        String auditSummary = stockChanged
                ? "Adjusted stock for " + saved.getProduct().getProductName()
                        + " (" + qtyBefore + " -> " + qtyAfter + "): " + trimmedReason
                : "Updated reorder level for " + saved.getProduct().getProductName()
                        + " (" + reorderBefore + " -> " + newReorderLevel + ")";

        auditRecorder.record(actor, "ADJUST_INVENTORY", "inventory", saved.getInventoryId(), auditSummary);

        if (stockChanged && eventType != null) {
            String productName = saved.getProduct().getProductName();
            String sku = saved.getProduct().getSku();
            String label = (sku == null || sku.isBlank()) ? productName : productName + " (" + sku + ")";
            String message = switch (eventType) {
                case "RESTOCK" -> "Restocked +" + (qtyAfter - qtyBefore) + " units to " + label + ".";
                case "DEDUCT" -> "Deducted " + (qtyBefore - qtyAfter) + " units from " + label + ".";
                default -> "Set " + label + " to " + qtyAfter + " units after a physical count.";
            };
            notificationService.notifyStockAdjustment(message);
            notificationService.notifyLowStockIfCrossed(productName, qtyBefore, qtyAfter, saved.getReorderLevel());
        }

        return inventoryMapper.toItemResponse(saved);
    }

    /**
     * Restocks or deducts across multiple inventory rows in a single transaction.
     * Any failing row rolls the whole batch back.
     *
     * @param request       the list of adjustments to apply
     * @param actorUsername the acting user, resolved for the stock events and audit log
     * @return the number of items adjusted
     */
    @Transactional
    public int bulkAdjustInventory(InventoryBulkAdjustRequest request, String actorUsername) {
        User actor = resolveActor(actorUsername);
        int totalRestocked = 0;
        int totalDeducted = 0;

        for (InventoryBulkAdjustRequest.Item entry : request.getItems()) {
            Inventory inv = inventoryRepository.findActiveByIdWithRelations(entry.getInventoryId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "Inventory item #" + entry.getInventoryId() + " not found."
                    ));

            String type = entry.getAdjustmentType().trim().toUpperCase();
            int qty = entry.getQuantity();
            String reason = entry.getReason().trim();
            int qtyBefore = inv.getQuantity();
            int actualBefore = inv.getActual();
            int qtyAfter;
            String eventType;

            if ("RESTOCK".equals(type)) {
                qtyAfter = qtyBefore + qty;
                inv.setExpected(inv.getExpected() + qty);
                totalRestocked += qty;
                eventType = "RESTOCK";
            } else if ("DEDUCT".equals(type)) {
                if (qty > qtyBefore) {
                    throw new BadRequestException(
                            "Cannot deduct " + qty + " from '" + inv.getProduct().getProductName()
                                    + "' (current stock: " + qtyBefore + ")."
                    );
                }
                qtyAfter = qtyBefore - qty;
                totalDeducted += qty;
                eventType = "DEDUCT";
            } else {
                throw new BadRequestException("Invalid bulk adjustment type: " + type);
            }

            inv.setQuantity(qtyAfter);
            inv.setActual(qtyAfter);
            Inventory saved = inventoryRepository.save(inv);

            recordStockEvent(saved, eventType, qtyBefore, qtyAfter, actualBefore, qtyAfter,
                    "BULK_ADJUSTMENT", reason, actor);
        }

        auditRecorder.record(actor, "BULK_ADJUST_INVENTORY", "inventory", null,
                "Bulk adjusted " + request.getItems().size()
                        + " item(s): +" + totalRestocked + " restocked, -" + totalDeducted + " deducted");

        return request.getItems().size();
    }

    /** Persists one stock-event row describing a quantity change. */
    private void recordStockEvent(
            Inventory inventory,
            String eventType,
            int qtyBefore,
            int qtyAfter,
            int actualBefore,
            int actualAfter,
            String referenceType,
            String reason,
            User actor
    ) {
        stockEventRepository.save(InventoryStockEvent.builder()
                .inventory(inventory)
                .eventType(eventType)
                .quantityBefore(qtyBefore)
                .quantityAfter(qtyAfter)
                .actualBefore(actualBefore)
                .actualAfter(actualAfter)
                .referenceType(referenceType)
                .reason(reason)
                .createdBy(actor)
                .build());
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}

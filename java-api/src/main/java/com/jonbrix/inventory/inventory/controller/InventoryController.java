package com.jonbrix.inventory.inventory.controller;

import com.jonbrix.inventory.inventory.dto.InventoryAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryBulkAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryDetailsResponse;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.dto.InventoryPageResponse;
import com.jonbrix.inventory.inventory.service.InventoryAdjustmentService;
import com.jonbrix.inventory.inventory.service.InventoryService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for inventory: listing, details, manual adjustments (single and
 * bulk), and archive/trash. Read and lifecycle work is delegated to
 * {@link InventoryService}; stock adjustments to {@link InventoryAdjustmentService}.
 */
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;
    private final InventoryAdjustmentService inventoryAdjustmentService;

    /** Lists inventory with pagination and optional category/stock-status/search filters. */
    @GetMapping
    public ResponseEntity<ApiResponse<InventoryPageResponse>> listInventory(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) String stockStatus,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(inventoryService.listInventory(page, size, categoryId, stockStatus, search))
        );
    }

    /** Returns full inventory details, including a page of its stock-event history. */
    @GetMapping("/{inventoryId}")
    public ResponseEntity<ApiResponse<InventoryDetailsResponse>> getInventoryDetails(
            @PathVariable Long inventoryId,
            @RequestParam(defaultValue = "1") int eventPage,
            @RequestParam(defaultValue = "10") int eventSize
    ) {
        return ResponseEntity.ok(
                ApiResponse.ok(inventoryService.getInventoryDetails(inventoryId, eventPage, eventSize))
        );
    }

    /** Applies a single manual adjustment (restock/deduct/physical count/reorder level). */
    @PutMapping("/{inventoryId}/adjust")
    public ResponseEntity<ApiResponse<InventoryItemResponse>> adjustInventory(
            @PathVariable Long inventoryId,
            @Valid @RequestBody InventoryAdjustRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        InventoryItemResponse updated = inventoryAdjustmentService.adjustInventory(inventoryId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Inventory updated successfully", updated));
    }

    /** Moves an inventory item to the Archived state. */
    @PutMapping("/{inventoryId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveInventory(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryService.archiveInventory(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item archived successfully"));
    }

    /** Moves an inventory item to Trash (soft delete). */
    @PutMapping("/{inventoryId}/trash")
    public ResponseEntity<ApiResponse<Void>> moveToTrash(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryService.moveToTrash(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item moved to trash"));
    }

    /** Applies restock/deduct adjustments across multiple inventory items at once. */
    @PostMapping("/bulk-adjust")
    public ResponseEntity<ApiResponse<Integer>> bulkAdjustInventory(
            @Valid @RequestBody InventoryBulkAdjustRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        int count = inventoryAdjustmentService.bulkAdjustInventory(request, actor);
        return ResponseEntity.ok(
                ApiResponse.ok("Adjusted " + count + " inventory item(s) successfully", count)
        );
    }
}

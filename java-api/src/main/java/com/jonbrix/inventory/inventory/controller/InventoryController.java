package com.jonbrix.inventory.inventory.controller;

import com.jonbrix.inventory.inventory.dto.InventoryAdjustRequest;
import com.jonbrix.inventory.inventory.dto.InventoryDetailsResponse;
import com.jonbrix.inventory.inventory.dto.InventoryItemResponse;
import com.jonbrix.inventory.inventory.dto.InventoryPageResponse;
import com.jonbrix.inventory.inventory.service.InventoryService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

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

    @PutMapping("/{inventoryId}/adjust")
    public ResponseEntity<ApiResponse<InventoryItemResponse>> adjustInventory(
            @PathVariable Long inventoryId,
            @Valid @RequestBody InventoryAdjustRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        InventoryItemResponse updated = inventoryService.adjustInventory(inventoryId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Inventory updated successfully", updated));
    }
}

package com.jonbrix.inventory.sales.controller;

import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CloseShiftRequest;
import com.jonbrix.inventory.sales.dto.PosCatalogItemResponse;
import com.jonbrix.inventory.sales.dto.PosCheckoutRequest;
import com.jonbrix.inventory.sales.dto.PosCheckoutResponse;
import com.jonbrix.inventory.sales.dto.StartShiftRequest;
import com.jonbrix.inventory.sales.service.PosService;
import com.jonbrix.inventory.sales.service.PosShiftService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST endpoints for the point-of-sale terminal: catalog and mechanic lookups,
 * cash-drawer shift operations, and sale checkout. Shift work is delegated to
 * {@link PosShiftService}; catalog/checkout to {@link PosService}.
 */
@RestController
@RequestMapping("/api/pos")
@RequiredArgsConstructor
public class PosController {

    private final PosService posService;
    private final PosShiftService posShiftService;

    /** Lists active catalog items for the POS grid. */
    @GetMapping("/catalog")
    public ResponseEntity<ApiResponse<List<PosCatalogItemResponse>>> getCatalog() {
        return ResponseEntity.ok(ApiResponse.ok(posService.getCatalog()));
    }

    /** Lists active mechanics available for service line items. */
    @GetMapping("/mechanics")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getActiveMechanics() {
        return ResponseEntity.ok(ApiResponse.ok(posService.getActiveMechanics()));
    }

    /** Returns the caller's currently open shift, if any. */
    @GetMapping("/shift/active")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> getActiveShift(Authentication authentication) {
        String actor = authentication == null ? null : authentication.getName();
        return ResponseEntity.ok(ApiResponse.ok(posShiftService.getActiveShift(actor)));
    }

    /** Starts a new cash-drawer shift for the caller. */
    @PostMapping("/shift/start")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> startShift(
            @Valid @RequestBody StartShiftRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        CashierShiftRowResponse shift = posShiftService.startShift(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Shift started successfully.", shift));
    }

    /** Closes an open cash-drawer shift with the counted cash. */
    @PutMapping("/shift/{shiftId}/close")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> closeShift(
            @PathVariable Long shiftId,
            @Valid @RequestBody CloseShiftRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        CashierShiftRowResponse shift = posShiftService.closeShift(shiftId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Shift closed successfully.", shift));
    }

    /** Completes a POS sale and returns the receipt. */
    @PostMapping("/checkout")
    public ResponseEntity<ApiResponse<PosCheckoutResponse>> checkout(
            @Valid @RequestBody PosCheckoutRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        PosCheckoutResponse receipt = posService.checkout(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Sale completed successfully.", receipt));
    }
}

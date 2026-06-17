package com.jonbrix.inventory.sales.controller;

import com.jonbrix.inventory.sales.dto.CashierShiftRowResponse;
import com.jonbrix.inventory.sales.dto.CloseShiftRequest;
import com.jonbrix.inventory.sales.dto.PosCatalogItemResponse;
import com.jonbrix.inventory.sales.dto.PosCheckoutRequest;
import com.jonbrix.inventory.sales.dto.PosCheckoutResponse;
import com.jonbrix.inventory.sales.dto.StartShiftRequest;
import com.jonbrix.inventory.sales.service.PosService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/pos")
@RequiredArgsConstructor
public class PosController {

    private final PosService posService;

    @GetMapping("/catalog")
    public ResponseEntity<ApiResponse<List<PosCatalogItemResponse>>> getCatalog() {
        return ResponseEntity.ok(ApiResponse.ok(posService.getCatalog()));
    }

    @GetMapping("/mechanics")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getActiveMechanics() {
        return ResponseEntity.ok(ApiResponse.ok(posService.getActiveMechanics()));
    }

    @GetMapping("/shift/active")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> getActiveShift(Authentication authentication) {
        String actor = authentication == null ? null : authentication.getName();
        return ResponseEntity.ok(ApiResponse.ok(posService.getActiveShift(actor)));
    }

    @PostMapping("/shift/start")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> startShift(
            @Valid @RequestBody StartShiftRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        CashierShiftRowResponse shift = posService.startShift(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Shift started successfully.", shift));
    }

    @PutMapping("/shift/{shiftId}/close")
    public ResponseEntity<ApiResponse<CashierShiftRowResponse>> closeShift(
            @PathVariable Long shiftId,
            @Valid @RequestBody CloseShiftRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        CashierShiftRowResponse shift = posService.closeShift(shiftId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Shift closed successfully.", shift));
    }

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

package com.jonbrix.inventory.mechanics.controller;

import com.jonbrix.inventory.mechanics.dto.MechanicListItemResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutHistoryResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicSummaryResponse;
import com.jonbrix.inventory.mechanics.dto.ServiceSplitRequest;
import com.jonbrix.inventory.mechanics.service.MechanicService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/mechanics")
@RequiredArgsConstructor
public class MechanicController {

    private final MechanicService mechanicService;

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<MechanicSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(mechanicService.getSummary()));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<MechanicListItemResponse>>> listMechanics(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                mechanicService.listMechanics(page, size, includeInactive, search)
        ));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<MechanicListItemResponse>> createMechanic(
            @Valid @RequestBody MechanicRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        MechanicListItemResponse created = mechanicService.createMechanic(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Mechanic added successfully.", created));
    }

    @PutMapping("/{mechanicId}")
    public ResponseEntity<ApiResponse<MechanicListItemResponse>> updateMechanic(
            @PathVariable Long mechanicId,
            @Valid @RequestBody MechanicRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        MechanicListItemResponse updated = mechanicService.updateMechanic(mechanicId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Mechanic updated successfully.", updated));
    }

    @PutMapping("/{mechanicId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        mechanicService.archiveMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Mechanic archived successfully.", null));
    }

    @PutMapping("/{mechanicId}/trash")
    public ResponseEntity<ApiResponse<Void>> trashMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        mechanicService.trashMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Mechanic moved to trash.", null));
    }

    @GetMapping("/{mechanicId}/payouts")
    public ResponseEntity<ApiResponse<MechanicPayoutHistoryResponse>> getPayoutHistory(
            @PathVariable Long mechanicId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(mechanicService.getPayoutHistory(mechanicId)));
    }

    @PostMapping("/{mechanicId}/payouts")
    public ResponseEntity<ApiResponse<MechanicPayoutResponse>> recordPayout(
            @PathVariable Long mechanicId,
            @Valid @RequestBody MechanicPayoutRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        MechanicPayoutResponse created = mechanicService.recordPayout(mechanicId, request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Payout recorded successfully.", created));
    }

    @PutMapping("/settings/split")
    public ResponseEntity<ApiResponse<MechanicSummaryResponse>> updateServiceSplit(
            @Valid @RequestBody ServiceSplitRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        MechanicSummaryResponse summary = mechanicService.updateServiceSplit(request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Service split settings updated.", summary));
    }
}

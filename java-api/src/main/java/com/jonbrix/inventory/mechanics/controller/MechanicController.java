package com.jonbrix.inventory.mechanics.controller;

import com.jonbrix.inventory.mechanics.dto.MechanicListItemResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutHistoryResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicPayoutResponse;
import com.jonbrix.inventory.mechanics.dto.MechanicRequest;
import com.jonbrix.inventory.mechanics.dto.MechanicSummaryResponse;
import com.jonbrix.inventory.mechanics.dto.ServiceSplitRequest;
import com.jonbrix.inventory.mechanics.service.MechanicPayoutService;
import com.jonbrix.inventory.mechanics.service.MechanicService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints for mechanics: the summary card, mechanic CRUD, archive/trash,
 * the service revenue split, and payouts. Mechanic and split work is delegated
 * to {@link MechanicService}; payouts to {@link MechanicPayoutService}.
 */
@RestController
@RequestMapping("/api/mechanics")
@RequiredArgsConstructor
public class MechanicController {

    private final MechanicService mechanicService;
    private final MechanicPayoutService mechanicPayoutService;

    /** Returns the mechanics summary card (revenue split between store and mechanics). */
    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<MechanicSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.ok(mechanicService.getSummary()));
    }

    /** Lists mechanics with pagination and optional status/search filters. */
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

    /** Creates a new mechanic. */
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

    /** Updates an existing mechanic. */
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

    /** Moves a mechanic to the Archived state. */
    @PutMapping("/{mechanicId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        mechanicService.archiveMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Mechanic archived successfully.", null));
    }

    /** Moves a mechanic to Trash (soft delete). */
    @PutMapping("/{mechanicId}/trash")
    public ResponseEntity<ApiResponse<Void>> trashMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        mechanicService.trashMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Mechanic moved to trash.", null));
    }

    /** Returns a mechanic's payout history with earned/paid/remaining balances. */
    @GetMapping("/{mechanicId}/payouts")
    public ResponseEntity<ApiResponse<MechanicPayoutHistoryResponse>> getPayoutHistory(
            @PathVariable Long mechanicId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(mechanicPayoutService.getPayoutHistory(mechanicId)));
    }

    /** Records a new payout for a mechanic. */
    @PostMapping("/{mechanicId}/payouts")
    public ResponseEntity<ApiResponse<MechanicPayoutResponse>> recordPayout(
            @PathVariable Long mechanicId,
            @Valid @RequestBody MechanicPayoutRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        MechanicPayoutResponse created = mechanicPayoutService.recordPayout(mechanicId, request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Payout recorded successfully.", created));
    }

    /** Updates the mechanic/store service revenue split. */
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

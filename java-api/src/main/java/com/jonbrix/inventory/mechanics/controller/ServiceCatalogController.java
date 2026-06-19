package com.jonbrix.inventory.mechanics.controller;

import com.jonbrix.inventory.mechanics.dto.ServiceItemRequest;
import com.jonbrix.inventory.mechanics.dto.ServiceItemResponse;
import com.jonbrix.inventory.mechanics.service.ServiceCatalogService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/services")
@RequiredArgsConstructor
public class ServiceCatalogController {

    private final ServiceCatalogService serviceCatalogService;

    @GetMapping
    public ResponseEntity<ApiResponse<PagedResponse<ServiceItemResponse>>> listServices(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                serviceCatalogService.listServices(page, size, includeInactive, search)
        ));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<ServiceItemResponse>> createService(
            @Valid @RequestBody ServiceItemRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        ServiceItemResponse created = serviceCatalogService.createService(request, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Service added successfully.", created));
    }

    @PutMapping("/{serviceId}")
    public ResponseEntity<ApiResponse<ServiceItemResponse>> updateService(
            @PathVariable Long serviceId,
            @Valid @RequestBody ServiceItemRequest request,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        ServiceItemResponse updated = serviceCatalogService.updateService(serviceId, request, actor);
        return ResponseEntity.ok(ApiResponse.ok("Service updated successfully.", updated));
    }

    @PutMapping("/{serviceId}/archive")
    public ResponseEntity<ApiResponse<Void>> archiveService(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        serviceCatalogService.archiveService(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Service archived successfully.", null));
    }

    @PutMapping("/{serviceId}/trash")
    public ResponseEntity<ApiResponse<Void>> trashService(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication == null ? null : authentication.getName();
        serviceCatalogService.trashService(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.ok("Service moved to trash.", null));
    }
}

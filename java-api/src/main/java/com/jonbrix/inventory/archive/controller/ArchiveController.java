package com.jonbrix.inventory.archive.controller;

import com.jonbrix.inventory.archive.dto.ArchiveRetentionResponse;
import com.jonbrix.inventory.archive.dto.ArchivedCustomerReturnItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedInventoryItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedMechanicItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedOrderItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedProductItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedRoleItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedSupplierItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedSupplierReturnItemResponse;
import com.jonbrix.inventory.archive.dto.ArchivedUserItemResponse;
import com.jonbrix.inventory.archive.dto.UpdateArchiveRetentionRequest;
import com.jonbrix.inventory.archive.service.ArchiveRetentionService;
import com.jonbrix.inventory.archive.service.CustomerReturnArchiveService;
import com.jonbrix.inventory.archive.service.InventoryArchiveService;
import com.jonbrix.inventory.archive.service.MechanicArchiveService;
import com.jonbrix.inventory.archive.service.ProductArchiveService;
import com.jonbrix.inventory.archive.service.PurchaseOrderArchiveService;
import com.jonbrix.inventory.archive.service.RoleArchiveService;
import com.jonbrix.inventory.archive.service.SupplierArchiveService;
import com.jonbrix.inventory.archive.service.SupplierReturnArchiveService;
import com.jonbrix.inventory.archive.service.UserArchiveService;
import com.jonbrix.inventory.shared.dto.ApiResponse;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * REST endpoints under {@code /api/archive}: the retention setting plus the
 * archived/deleted lifecycle (list, restore, move-to-trash, move-to-archive,
 * permanent delete) for every archivable entity type. Each entity is delegated to
 * its own focused service, so this controller only wires HTTP to the right one.
 */
@RestController
@RequestMapping("/api/archive")
@RequiredArgsConstructor
public class ArchiveController {

    private final ArchiveRetentionService archiveRetentionService;
    private final InventoryArchiveService inventoryArchiveService;
    private final ProductArchiveService productArchiveService;
    private final SupplierArchiveService supplierArchiveService;
    private final PurchaseOrderArchiveService purchaseOrderArchiveService;
    private final SupplierReturnArchiveService supplierReturnArchiveService;
    private final CustomerReturnArchiveService customerReturnArchiveService;
    private final MechanicArchiveService mechanicArchiveService;
    private final UserArchiveService userArchiveService;
    private final RoleArchiveService roleArchiveService;

    /** Returns the configured Deleted Folder auto-delete retention period. */
    @GetMapping("/retention")
    public ResponseEntity<ApiResponse<ArchiveRetentionResponse>> getRetention() {
        return ResponseEntity.ok(ApiResponse.ok(archiveRetentionService.getRetentionSetting()));
    }

    /** Updates the Deleted Folder auto-delete retention period. */
    @PutMapping("/retention")
    public ResponseEntity<ApiResponse<ArchiveRetentionResponse>> updateRetention(
            @Valid @RequestBody UpdateArchiveRetentionRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ArchiveRetentionResponse updated = archiveRetentionService.updateRetentionSetting(request.getRetentionDays(), actor);
        return ResponseEntity.ok(ApiResponse.ok("Auto-delete schedule updated", updated));
    }

    /** Lists archived or deleted inventory items (paged, optional search). */
    @GetMapping("/inventory")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedInventoryItemResponse>>> listArchivedInventory(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                inventoryArchiveService.listArchivedInventory(stage, page, size, search)
        ));
    }

    /** Restores an inventory item (and its product) to active status. */
    @PutMapping("/inventory/{inventoryId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreInventory(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.restoreInventory(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item restored successfully"));
    }

    /** Moves an inventory item to the Deleted Folder. */
    @PutMapping("/inventory/{inventoryId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveInventoryToTrash(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.moveInventoryToTrash(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item moved to Deleted Folder"));
    }

    /** Moves an inventory item from the Deleted Folder back to the Archive. */
    @PutMapping("/inventory/{inventoryId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveInventoryToArchive(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.moveInventoryToArchive(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item moved to Archive"));
    }

    /** Permanently deletes an inventory item from the Deleted Folder. */
    @DeleteMapping("/inventory/{inventoryId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteInventory(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.permanentDeleteInventory(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item permanently deleted"));
    }

    /** Lists archived or deleted products (paged, optional search). */
    @GetMapping("/products")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedProductItemResponse>>> listArchivedProducts(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                productArchiveService.listArchivedProducts(stage, page, size, search)
        ));
    }

    /** Restores a product (and its linked inventory row) to active status. */
    @PutMapping("/products/{productId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.restoreProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product restored successfully"));
    }

    /** Moves a product to the Deleted Folder. */
    @PutMapping("/products/{productId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveProductToTrash(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.moveProductToTrash(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to Deleted Folder"));
    }

    /** Moves a product from the Deleted Folder back to the Archive. */
    @PutMapping("/products/{productId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveProductToArchive(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.moveProductToArchive(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to Archive"));
    }

    /** Permanently deletes a product from the Deleted Folder. */
    @DeleteMapping("/products/{productId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.permanentDeleteProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product permanently deleted"));
    }

    /** Lists archived or deleted suppliers (paged, optional search). */
    @GetMapping("/suppliers")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedSupplierItemResponse>>> listArchivedSuppliers(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                supplierArchiveService.listArchivedSuppliers(stage, page, size, search)
        ));
    }

    /** Restores a supplier to active status. */
    @PutMapping("/suppliers/{supplierId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreSupplier(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.restoreSupplier(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier restored successfully"));
    }

    /** Moves a supplier to the Deleted Folder. */
    @PutMapping("/suppliers/{supplierId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierToTrash(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.moveSupplierToTrash(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier moved to Deleted Folder"));
    }

    /** Moves a supplier from the Deleted Folder back to the Archive. */
    @PutMapping("/suppliers/{supplierId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveSupplierToArchive(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.moveSupplierToArchive(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier moved to Archive"));
    }

    /** Permanently deletes a supplier from the Deleted Folder. */
    @DeleteMapping("/suppliers/{supplierId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteSupplier(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.permanentDeleteSupplier(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier permanently deleted"));
    }

    /** Lists archived or deleted purchase orders (paged, optional search). */
    @GetMapping("/orders")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedOrderItemResponse>>> listArchivedOrders(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                purchaseOrderArchiveService.listArchivedOrders(stage, page, size, search)
        ));
    }

    /** Restores a purchase order, re-applying its previous status and stock effect. */
    @PutMapping("/orders/{orderId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.restoreOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order restored successfully"));
    }

    /** Moves a purchase order to the Deleted Folder. */
    @PutMapping("/orders/{orderId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveOrderToTrash(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.moveOrderToTrash(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order moved to Deleted Folder"));
    }

    /** Moves a purchase order from the Deleted Folder back to the Archive. */
    @PutMapping("/orders/{orderId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveOrderToArchive(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.moveOrderToArchive(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order moved to Archive"));
    }

    /** Permanently deletes a purchase order from the Deleted Folder. */
    @DeleteMapping("/orders/{orderId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.permanentDeleteOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order permanently deleted"));
    }

    /** Lists archived or deleted supplier returns (paged, optional search). */
    @GetMapping("/supplier-returns")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedSupplierReturnItemResponse>>> listArchivedSupplierReturns(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                supplierReturnArchiveService.listArchivedSupplierReturns(stage, page, size, search)
        ));
    }

    /** Restores a supplier return to active status. */
    @PutMapping("/supplier-returns/{returnId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.restoreSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return restored successfully"));
    }

    /** Moves a supplier return to the Deleted Folder. */
    @PutMapping("/supplier-returns/{returnId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.moveSupplierReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to Deleted Folder"));
    }

    /** Moves a supplier return from the Deleted Folder back to the Archive. */
    @PutMapping("/supplier-returns/{returnId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToArchive(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.moveSupplierReturnToArchive(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to Archive"));
    }

    /** Permanently deletes a supplier return from the Deleted Folder. */
    @DeleteMapping("/supplier-returns/{returnId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.permanentDeleteSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return permanently deleted"));
    }

    /** Lists archived or deleted customer returns (paged, optional search). */
    @GetMapping("/customer-returns")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedCustomerReturnItemResponse>>> listArchivedCustomerReturns(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                customerReturnArchiveService.listArchivedCustomerReturns(stage, page, size, search)
        ));
    }

    /** Restores a customer return, re-applying its stock-return effect. */
    @PutMapping("/customer-returns/{returnId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.restoreCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return restored successfully"));
    }

    /** Moves a customer return to the Deleted Folder. */
    @PutMapping("/customer-returns/{returnId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.moveCustomerReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to Deleted Folder"));
    }

    /** Moves a customer return from the Deleted Folder back to the Archive. */
    @PutMapping("/customer-returns/{returnId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToArchive(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.moveCustomerReturnToArchive(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to Archive"));
    }

    /** Permanently deletes a customer return from the Deleted Folder. */
    @DeleteMapping("/customer-returns/{returnId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.permanentDeleteCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return permanently deleted"));
    }

    /** Lists archived or deleted mechanics and service-catalog items (paged, optional search). */
    @GetMapping("/services")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedMechanicItemResponse>>> listArchivedMechanics(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                mechanicArchiveService.listArchivedMechanics(stage, page, size, search)
        ));
    }

    /** Restores a mechanic to active status. */
    @PutMapping("/services/{mechanicId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.restoreMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic restored successfully"));
    }

    /** Moves a mechanic to the Deleted Folder. */
    @PutMapping("/services/{mechanicId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveMechanicToTrash(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveMechanicToTrash(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic moved to Deleted Folder"));
    }

    /** Moves a mechanic from the Deleted Folder back to the Archive. */
    @PutMapping("/services/{mechanicId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveMechanicToArchive(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveMechanicToArchive(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic moved to Archive"));
    }

    /** Permanently deletes a mechanic from the Deleted Folder. */
    @DeleteMapping("/services/{mechanicId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.permanentDeleteMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic permanently deleted"));
    }

    /** Restores a service-catalog item to active status. */
    @PutMapping("/service-catalog/{serviceId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreServiceCatalogItem(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.restoreServiceCatalogItem(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service restored successfully"));
    }

    /** Moves a service-catalog item to the Deleted Folder. */
    @PutMapping("/service-catalog/{serviceId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveServiceCatalogItemToTrash(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveServiceCatalogItemToTrash(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service moved to Deleted Folder"));
    }

    /** Moves a service-catalog item from the Deleted Folder back to the Archive. */
    @PutMapping("/service-catalog/{serviceId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveServiceCatalogItemToArchive(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveServiceCatalogItemToArchive(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service moved to Archive"));
    }

    /** Permanently deletes a service-catalog item from the Deleted Folder. */
    @DeleteMapping("/service-catalog/{serviceId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteServiceCatalogItem(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.permanentDeleteServiceCatalogItem(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service permanently deleted"));
    }

    /** Lists archived or deleted users (paged, optional search). */
    @GetMapping("/users")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedUserItemResponse>>> listArchivedUsers(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                userArchiveService.listArchivedUsers(stage, page, size, search)
        ));
    }

    /** Restores a user to active status after a duplicate-username/email check. */
    @PutMapping("/users/{userId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.restoreUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User restored successfully"));
    }

    /** Moves a user to the Deleted Folder. */
    @PutMapping("/users/{userId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveUserToTrash(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.moveUserToTrash(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User moved to Deleted Folder"));
    }

    /** Moves a user from the Deleted Folder back to the Archive. */
    @PutMapping("/users/{userId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveUserToArchive(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.moveUserToArchive(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User moved to Archive"));
    }

    /** Permanently deletes a user from the Deleted Folder. */
    @DeleteMapping("/users/{userId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.permanentDeleteUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User permanently deleted"));
    }

    /** Lists archived or deleted roles (paged, optional search). */
    @GetMapping("/roles")
    public ResponseEntity<ApiResponse<PagedResponse<ArchivedRoleItemResponse>>> listArchivedRoles(
            @RequestParam(defaultValue = "Archived") String stage,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String search
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                roleArchiveService.listArchivedRoles(stage, page, size, search)
        ));
    }

    /** Restores a role to active status (the Administrator role is protected). */
    @PutMapping("/roles/{roleId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreRole(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.restoreRole(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role restored successfully"));
    }

    /** Moves a role to the Deleted Folder (the Administrator role is protected). */
    @PutMapping("/roles/{roleId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveRoleToTrash(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.moveRoleToTrash(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role moved to Deleted Folder"));
    }

    /** Moves a role from the Deleted Folder back to the Archive. */
    @PutMapping("/roles/{roleId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveRoleToArchive(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.moveRoleToArchive(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role moved to Archive"));
    }

    /** Permanently deletes a role from the Deleted Folder (the Administrator role is protected). */
    @DeleteMapping("/roles/{roleId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteRole(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.permanentDeleteRole(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role permanently deleted"));
    }
}

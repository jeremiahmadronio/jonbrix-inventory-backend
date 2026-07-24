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

    @GetMapping("/retention")
    public ResponseEntity<ApiResponse<ArchiveRetentionResponse>> getRetention() {
        return ResponseEntity.ok(ApiResponse.ok(archiveRetentionService.getRetentionSetting()));
    }

    @PutMapping("/retention")
    public ResponseEntity<ApiResponse<ArchiveRetentionResponse>> updateRetention(
            @Valid @RequestBody UpdateArchiveRetentionRequest request,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        ArchiveRetentionResponse updated = archiveRetentionService.updateRetentionSetting(request.getRetentionDays(), actor);
        return ResponseEntity.ok(ApiResponse.ok("Auto-delete schedule updated", updated));
    }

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

    @PutMapping("/inventory/{inventoryId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreInventory(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.restoreInventory(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item restored successfully"));
    }

    @PutMapping("/inventory/{inventoryId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveInventoryToTrash(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.moveInventoryToTrash(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item moved to Deleted Folder"));
    }

    @PutMapping("/inventory/{inventoryId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveInventoryToArchive(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.moveInventoryToArchive(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item moved to Archive"));
    }

    @DeleteMapping("/inventory/{inventoryId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteInventory(
            @PathVariable Long inventoryId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        inventoryArchiveService.permanentDeleteInventory(inventoryId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Inventory item permanently deleted"));
    }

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

    @PutMapping("/products/{productId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.restoreProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product restored successfully"));
    }

    @PutMapping("/products/{productId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveProductToTrash(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.moveProductToTrash(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to Deleted Folder"));
    }

    @PutMapping("/products/{productId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveProductToArchive(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.moveProductToArchive(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product moved to Archive"));
    }

    @DeleteMapping("/products/{productId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteProduct(
            @PathVariable Long productId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        productArchiveService.permanentDeleteProduct(productId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Product permanently deleted"));
    }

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

    @PutMapping("/suppliers/{supplierId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreSupplier(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.restoreSupplier(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier restored successfully"));
    }

    @PutMapping("/suppliers/{supplierId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierToTrash(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.moveSupplierToTrash(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier moved to Deleted Folder"));
    }

    @PutMapping("/suppliers/{supplierId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveSupplierToArchive(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.moveSupplierToArchive(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier moved to Archive"));
    }

    @DeleteMapping("/suppliers/{supplierId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteSupplier(
            @PathVariable Long supplierId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierArchiveService.permanentDeleteSupplier(supplierId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier permanently deleted"));
    }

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

    @PutMapping("/orders/{orderId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.restoreOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order restored successfully"));
    }

    @PutMapping("/orders/{orderId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveOrderToTrash(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.moveOrderToTrash(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order moved to Deleted Folder"));
    }

    @PutMapping("/orders/{orderId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveOrderToArchive(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.moveOrderToArchive(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order moved to Archive"));
    }

    @DeleteMapping("/orders/{orderId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteOrder(
            @PathVariable Long orderId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        purchaseOrderArchiveService.permanentDeleteOrder(orderId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Purchase order permanently deleted"));
    }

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

    @PutMapping("/supplier-returns/{returnId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.restoreSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return restored successfully"));
    }

    @PutMapping("/supplier-returns/{returnId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.moveSupplierReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to Deleted Folder"));
    }

    @PutMapping("/supplier-returns/{returnId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveSupplierReturnToArchive(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.moveSupplierReturnToArchive(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return moved to Archive"));
    }

    @DeleteMapping("/supplier-returns/{returnId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteSupplierReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        supplierReturnArchiveService.permanentDeleteSupplierReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Supplier return permanently deleted"));
    }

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

    @PutMapping("/customer-returns/{returnId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.restoreCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return restored successfully"));
    }

    @PutMapping("/customer-returns/{returnId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToTrash(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.moveCustomerReturnToTrash(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to Deleted Folder"));
    }

    @PutMapping("/customer-returns/{returnId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveCustomerReturnToArchive(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.moveCustomerReturnToArchive(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return moved to Archive"));
    }

    @DeleteMapping("/customer-returns/{returnId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteCustomerReturn(
            @PathVariable Long returnId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        customerReturnArchiveService.permanentDeleteCustomerReturn(returnId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Customer return permanently deleted"));
    }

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

    @PutMapping("/services/{mechanicId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.restoreMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic restored successfully"));
    }

    @PutMapping("/services/{mechanicId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveMechanicToTrash(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveMechanicToTrash(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic moved to Deleted Folder"));
    }

    @PutMapping("/services/{mechanicId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveMechanicToArchive(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveMechanicToArchive(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic moved to Archive"));
    }

    @DeleteMapping("/services/{mechanicId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteMechanic(
            @PathVariable Long mechanicId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.permanentDeleteMechanic(mechanicId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Mechanic permanently deleted"));
    }

    @PutMapping("/service-catalog/{serviceId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreServiceCatalogItem(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.restoreServiceCatalogItem(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service restored successfully"));
    }

    @PutMapping("/service-catalog/{serviceId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveServiceCatalogItemToTrash(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveServiceCatalogItemToTrash(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service moved to Deleted Folder"));
    }

    @PutMapping("/service-catalog/{serviceId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveServiceCatalogItemToArchive(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.moveServiceCatalogItemToArchive(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service moved to Archive"));
    }

    @DeleteMapping("/service-catalog/{serviceId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteServiceCatalogItem(
            @PathVariable Long serviceId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        mechanicArchiveService.permanentDeleteServiceCatalogItem(serviceId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Service permanently deleted"));
    }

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

    @PutMapping("/users/{userId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.restoreUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User restored successfully"));
    }

    @PutMapping("/users/{userId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveUserToTrash(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.moveUserToTrash(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User moved to Deleted Folder"));
    }

    @PutMapping("/users/{userId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveUserToArchive(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.moveUserToArchive(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User moved to Archive"));
    }

    @DeleteMapping("/users/{userId}/permanent")
    public ResponseEntity<ApiResponse<Void>> permanentDeleteUser(
            @PathVariable Long userId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        userArchiveService.permanentDeleteUser(userId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("User permanently deleted"));
    }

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

    @PutMapping("/roles/{roleId}/restore")
    public ResponseEntity<ApiResponse<Void>> restoreRole(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.restoreRole(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role restored successfully"));
    }

    @PutMapping("/roles/{roleId}/move-to-trash")
    public ResponseEntity<ApiResponse<Void>> moveRoleToTrash(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.moveRoleToTrash(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role moved to Deleted Folder"));
    }

    @PutMapping("/roles/{roleId}/move-to-archive")
    public ResponseEntity<ApiResponse<Void>> moveRoleToArchive(
            @PathVariable Long roleId,
            Authentication authentication
    ) {
        String actor = authentication != null ? authentication.getName() : null;
        roleArchiveService.moveRoleToArchive(roleId, actor);
        return ResponseEntity.ok(ApiResponse.okMessage("Role moved to Archive"));
    }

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

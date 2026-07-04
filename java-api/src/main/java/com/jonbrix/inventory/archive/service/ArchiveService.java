package com.jonbrix.inventory.archive.service;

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
import com.jonbrix.inventory.auth.model.PermissionCatalog;
import com.jonbrix.inventory.auth.model.Role;
import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.RoleRepository;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.inventory.model.Inventory;
import com.jonbrix.inventory.inventory.repository.InventoryRepository;
import com.jonbrix.inventory.inventory.repository.InventoryStockEventRepository;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import com.jonbrix.inventory.shared.settings.model.SystemSetting;
import com.jonbrix.inventory.shared.settings.repository.SystemSettingRepository;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ArchiveService {

    private static final String RETENTION_SETTING_KEY = "deleted_folder_retention_days";
    private static final int DEFAULT_RETENTION_DAYS = 30;

    private final InventoryRepository inventoryRepository;
    private final InventoryStockEventRepository stockEventRepository;
    private final ProductRepository productRepository;
    private final SupplierRepository supplierRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;
    private final MechanicRepository mechanicRepository;
    private final SystemSettingRepository systemSettingRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public ArchiveRetentionResponse getRetentionSetting() {
        int days = readRetentionDays();
        return ArchiveRetentionResponse.builder()
                .retentionDays(days)
                .autoDeleteEnabled(days > 0)
                .build();
    }

    @Transactional
    public ArchiveRetentionResponse updateRetentionSetting(int retentionDays, String actorUsername) {
        if (retentionDays < 0 || retentionDays > 3650) {
            throw new BadRequestException("Retention days must be between 0 and 3650.");
        }

        SystemSetting setting = systemSettingRepository.findById(RETENTION_SETTING_KEY)
                .orElseGet(() -> SystemSetting.builder()
                        .settingKey(RETENTION_SETTING_KEY)
                        .description("Auto-delete retention period in days for Deleted Folder")
                        .build());

        setting.setSettingValue(String.valueOf(retentionDays));
        systemSettingRepository.save(setting);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("UPDATE_SETTINGS")
                .entityType("system_settings")
                .entityId(null)
                .details(retentionDays == 0
                        ? "Disabled Deleted Folder auto-delete retention (manual deletion only)."
                        : "Updated Deleted Folder auto-delete retention to " + retentionDays + " days.")
                .build());

        return ArchiveRetentionResponse.builder()
                .retentionDays(retentionDays)
                .autoDeleteEnabled(retentionDays > 0)
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedInventoryItemResponse> listArchivedInventory(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        Specification<Inventory> spec = (root, cq, cb) -> {
            Join<Inventory, Product> product = root.join("product");
            Join<Product, Category> category = product.join("category", JoinType.LEFT);
            Join<Product, Supplier> supplier = product.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.isNull(product.get("purgedAt")));
            predicates.add(cb.isFalse(product.get("isService")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(product.get("productName")), pattern),
                        cb.like(cb.lower(product.get("sku")), pattern),
                        cb.like(cb.lower(category.get("categoryName")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("updatedAt"))
                : Sort.by(Sort.Order.desc("updatedAt"));

        Page<Inventory> result = inventoryRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedInventoryItemResponse> items = result.getContent().stream()
                .map(inv -> toArchivedInventoryResponse(inv, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedInventoryItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted inventory item not found."));

        if (!"Archived".equals(inv.getStatus()) && !"Deleted".equals(inv.getStatus())) {
            throw new BadRequestException("Inventory item is already active.");
        }

        Product product = inv.getProduct();
        inv.setStatus("Active");
        inv.setDeletedAt(null);
        if (product.getPurgedAt() == null) {
            product.setStatus("Active");
            product.setDeletedAt(null);
        }
        inventoryRepository.save(inv);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Restored inventory item to active: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void moveInventoryToTrash(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived inventory item not found."));

        if (!"Archived".equals(inv.getStatus()) && !"Active".equals(inv.getStatus())) {
            throw new BadRequestException("Inventory item is already in the Deleted Folder.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Product product = inv.getProduct();
        inv.setStatus("Deleted");
        inv.setDeletedAt(now);
        if (product.getPurgedAt() == null) {
            product.setStatus("Deleted");
            product.setDeletedAt(now);
        }
        inventoryRepository.save(inv);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Moved inventory item to Deleted Folder: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void moveInventoryToArchive(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted inventory item not found."));

        if (!"Deleted".equals(inv.getStatus()) && inv.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        Product product = inv.getProduct();
        inv.setStatus("Archived");
        inv.setDeletedAt(null);
        if (product.getPurgedAt() == null) {
            product.setStatus("Archived");
            product.setDeletedAt(null);
        }
        inventoryRepository.save(inv);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Moved inventory item from Deleted Folder to Archive: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void permanentDeleteInventory(Long inventoryId, String actorUsername) {
        Inventory inv = inventoryRepository.findByIdWithRelationsNotPurged(inventoryId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted inventory item not found."));

        if (!"Deleted".equals(inv.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        Product product = inv.getProduct();
        if (inv.getDeletedAt() == null) {
            inv.setDeletedAt(now);
        }
        inv.setPurgedAt(now);
        inventoryRepository.save(inv);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_INVENTORY")
                .entityType("inventory")
                .entityId(inventoryId)
                .details("Permanently deleted inventory item: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    // ──────────────────────────── PRODUCTS (MASTER) ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedProductItemResponse> listArchivedProducts(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        Specification<Product> spec = (root, cq, cb) -> {
            Join<Product, Category> category = root.join("category", JoinType.LEFT);
            Join<Product, Supplier> supplier = root.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.isFalse(root.get("isService")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("productName")), pattern),
                        cb.like(cb.lower(root.get("sku")), pattern),
                        cb.like(cb.lower(category.get("categoryName")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("createdAt"))
                : Sort.by(Sort.Order.desc("createdAt"));

        Page<Product> result = productRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedProductItemResponse> items = result.getContent().stream()
                .map(p -> toArchivedProductResponse(p, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedProductItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreProduct(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted product not found."));

        if (!"Archived".equals(product.getStatus()) && !"Deleted".equals(product.getStatus())) {
            throw new BadRequestException("Product is already active.");
        }

        product.setStatus("Active");
        product.setDeletedAt(null);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Active");
                inv.setDeletedAt(null);
                inventoryRepository.save(inv);
            }
        });

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_PRODUCT")
                .entityType("product")
                .entityId(productId)
                .details("Restored product to active: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void moveProductToTrash(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived product not found."));

        if (!"Archived".equals(product.getStatus()) && !"Active".equals(product.getStatus())) {
            throw new BadRequestException("Product is already in the Deleted Folder.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        product.setStatus("Deleted");
        product.setDeletedAt(now);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Deleted");
                inv.setDeletedAt(now);
                inventoryRepository.save(inv);
            }
        });

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_PRODUCT")
                .entityType("product")
                .entityId(productId)
                .details("Moved product to Deleted Folder: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void moveProductToArchive(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted product not found."));

        if (!"Deleted".equals(product.getStatus()) && product.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        product.setStatus("Archived");
        product.setDeletedAt(null);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Archived");
                inv.setDeletedAt(null);
                inventoryRepository.save(inv);
            }
        });

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_PRODUCT")
                .entityType("product")
                .entityId(productId)
                .details("Moved product from Deleted Folder to Archive: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    @Transactional
    public void permanentDeleteProduct(Long productId, String actorUsername) {
        Product product = productRepository.findByIdWithRelationsNotPurged(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted product not found."));

        if (!"Deleted".equals(product.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (product.getDeletedAt() == null) {
            product.setDeletedAt(now);
        }
        product.setPurgedAt(now);
        productRepository.save(product);

        inventoryRepository.findByProductProductId(productId).ifPresent(inv -> {
            if (inv.getPurgedAt() == null) {
                inv.setStatus("Deleted");
                if (inv.getDeletedAt() == null) {
                    inv.setDeletedAt(now);
                }
                inv.setPurgedAt(now);
                inventoryRepository.save(inv);
            }
        });

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_PRODUCT")
                .entityType("product")
                .entityId(productId)
                .details("Permanently deleted product: " + product.getProductName() + " (" + product.getSku() + ")")
                .build());
    }

    private ArchivedProductItemResponse toArchivedProductResponse(
            Product p,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = p.getDeletedAt() != null ? p.getDeletedAt() : p.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedProductItemResponse.builder()
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized")
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .status(p.getStatus())
                .createdAt(p.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    // ──────────────────────────── SUPPLIERS ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedSupplierItemResponse> listArchivedSuppliers(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        List<Supplier> raw = "Archived".equals(normalizedStage)
                ? supplierRepository.findAllArchived()
                : supplierRepository.findAllDeleted();

        List<Supplier> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(s -> containsIgnoreCase(s.getSupplierName(), query)
                                || containsIgnoreCase(s.getEmail(), query)
                                || containsIgnoreCase(s.getContactNumber(), query)
                                || containsIgnoreCase(s.getAddress(), query))
                        .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedSupplierItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(s -> toArchivedSupplierResponse(s, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedSupplierItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreSupplier(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted supplier not found."));

        if (!"Archived".equals(supplier.getStatus()) && !"Deleted".equals(supplier.getStatus())) {
            throw new BadRequestException("Supplier is already active.");
        }

        supplier.setStatus("Active");
        supplier.setDeletedAt(null);
        supplierRepository.save(supplier);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_SUPPLIER")
                .entityType("supplier")
                .entityId(supplierId)
                .details("Restored supplier to active: " + supplier.getSupplierName())
                .build());
    }

    @Transactional
    public void moveSupplierToTrash(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived supplier not found."));

        if (!"Archived".equals(supplier.getStatus()) && !"Active".equals(supplier.getStatus())) {
            throw new BadRequestException("Supplier is already in the Deleted Folder.");
        }

        supplier.setStatus("Deleted");
        supplier.setDeletedAt(OffsetDateTime.now());
        supplierRepository.save(supplier);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_SUPPLIER")
                .entityType("supplier")
                .entityId(supplierId)
                .details("Moved supplier to Deleted Folder: " + supplier.getSupplierName())
                .build());
    }

    @Transactional
    public void moveSupplierToArchive(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier not found."));

        if (!"Deleted".equals(supplier.getStatus()) && supplier.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        supplier.setStatus("Archived");
        supplier.setDeletedAt(null);
        supplierRepository.save(supplier);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_SUPPLIER")
                .entityType("supplier")
                .entityId(supplierId)
                .details("Moved supplier from Deleted Folder to Archive: " + supplier.getSupplierName())
                .build());
    }

    @Transactional
    public void permanentDeleteSupplier(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier not found."));

        if (!"Deleted".equals(supplier.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (supplier.getDeletedAt() == null) {
            supplier.setDeletedAt(now);
        }
        supplier.setPurgedAt(now);
        supplierRepository.save(supplier);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_SUPPLIER")
                .entityType("supplier")
                .entityId(supplierId)
                .details("Permanently deleted supplier: " + supplier.getSupplierName())
                .build());
    }

    private ArchivedSupplierItemResponse toArchivedSupplierResponse(
            Supplier s,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = s.getDeletedAt() != null ? s.getDeletedAt() : s.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedSupplierItemResponse.builder()
                .supplierId(s.getSupplierId())
                .supplierName(s.getSupplierName())
                .contactNumber(s.getContactNumber())
                .email(s.getEmail())
                .address(s.getAddress())
                .status(s.getStatus())
                .createdAt(s.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private boolean containsIgnoreCase(String value, String queryLower) {
        return value != null && value.toLowerCase().contains(queryLower);
    }

    // ──────────────────────────── ORDERS ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedOrderItemResponse> listArchivedOrders(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        Specification<PurchaseOrder> spec = (root, cq, cb) -> {
            Join<PurchaseOrder, Supplier> supplier = root.join("supplier", JoinType.LEFT);

            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.equal(root.get("status"), "Deleted"));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("orderCode")), pattern),
                        cb.like(cb.lower(supplier.get("supplierName")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Sort sort = "Deleted".equals(normalizedStage)
                ? Sort.by(Sort.Order.desc("deletedAt"), Sort.Order.desc("createdAt"))
                : Sort.by(Sort.Order.desc("createdAt"));

        Page<PurchaseOrder> result = purchaseOrderRepository.findAll(
                spec,
                PageRequest.of(safePage - 1, safeSize, sort)
        );

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedOrderItemResponse> items = result.getContent().stream()
                .map(o -> toArchivedOrderResponse(o, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedOrderItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    @Transactional
    public void restoreOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted purchase order not found."));

        if (!"Archived".equals(order.getStatus()) && !"Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Purchase order is already active.");
        }

        String restoredStatus;
        if (order.getPreviousStatus() != null
                && !order.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(order.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(order.getPreviousStatus())) {
            restoredStatus = order.getPreviousStatus();
        } else if (order.getVoidedAt() != null) {
            restoredStatus = "Voided";
        } else if (stockEventRepository.existsByReferenceTypeAndReferenceId("PURCHASE_ORDER", order.getOrderCode())) {
            restoredStatus = "Received";
        } else {
            restoredStatus = "Pending";
        }

        order.setStatus(restoredStatus);
        order.setPreviousStatus(null);
        order.setDeletedAt(null);
        purchaseOrderRepository.save(order);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_PURCHASE_ORDER")
                .entityType("purchase_order")
                .entityId(orderId)
                .details("Restored purchase order " + order.getOrderCode() + " as " + restoredStatus)
                .build());
    }

    @Transactional
    public void moveOrderToTrash(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived purchase order not found."));

        if ("Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Purchase order is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(order.getStatus())) {
            order.setPreviousStatus(order.getStatus());
        }
        order.setStatus("Deleted");
        order.setDeletedAt(OffsetDateTime.now());
        purchaseOrderRepository.save(order);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_PURCHASE_ORDER")
                .entityType("purchase_order")
                .entityId(orderId)
                .details("Moved purchase order to Deleted Folder: " + order.getOrderCode())
                .build());
    }

    @Transactional
    public void moveOrderToArchive(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted purchase order not found."));

        if (!"Deleted".equals(order.getStatus()) && order.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        order.setStatus("Archived");
        order.setDeletedAt(null);
        purchaseOrderRepository.save(order);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_PURCHASE_ORDER")
                .entityType("purchase_order")
                .entityId(orderId)
                .details("Moved purchase order from Deleted Folder to Archive: " + order.getOrderCode())
                .build());
    }

    @Transactional
    public void permanentDeleteOrder(Long orderId, String actorUsername) {
        PurchaseOrder order = purchaseOrderRepository.findByIdWithRelationsNotPurged(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted purchase order not found."));

        if (!"Deleted".equals(order.getStatus())) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (order.getDeletedAt() == null) {
            order.setDeletedAt(now);
        }
        order.setPurgedAt(now);
        purchaseOrderRepository.save(order);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_PURCHASE_ORDER")
                .entityType("purchase_order")
                .entityId(orderId)
                .details("Permanently deleted purchase order: " + order.getOrderCode())
                .build());
    }

    private ArchivedOrderItemResponse toArchivedOrderResponse(
            PurchaseOrder o,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = o.getDeletedAt() != null ? o.getDeletedAt() : o.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        int totalItems = 0;
        if (o.getItems() != null) {
            for (PurchaseOrderItem item : o.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        return ArchivedOrderItemResponse.builder()
                .orderId(o.getOrderId())
                .orderCode(o.getOrderCode())
                .supplierName(o.getSupplier() != null ? o.getSupplier().getSupplierName() : "—")
                .expectedDelivery(o.getExpectedDelivery())
                .totalItems(totalItems)
                .status(o.getStatus())
                .createdAt(o.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    // ──────────────────────────── SUPPLIER RETURNS ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedSupplierReturnItemResponse> listArchivedSupplierReturns(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        List<SupplierReturn> raw = "Archived".equals(normalizedStage)
                ? supplierReturnRepository.findAllArchivedWithRelations()
                : supplierReturnRepository.findAllDeletedWithRelations();

        List<SupplierReturn> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> {
                            String code = formatSupplierReturnCode(r.getReturnId());
                            String supplierName = r.getSupplier() != null ? r.getSupplier().getSupplierName() : null;
                            return containsIgnoreCase(code, query)
                                    || containsIgnoreCase(supplierName, query)
                                    || containsIgnoreCase(r.getReason(), query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedSupplierReturnItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedSupplierReturnResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedSupplierReturnItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted supplier return not found."));

        if (!"Archived".equals(sr.getStatus()) && !"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Supplier return is already active.");
        }

        String restoredStatus;
        if (sr.getPreviousStatus() != null
                && !sr.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(sr.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(sr.getPreviousStatus())) {
            restoredStatus = sr.getPreviousStatus();
        } else if (sr.getResolvedAt() != null) {
            restoredStatus = "Approved";
        } else {
            restoredStatus = "Pending";
        }

        sr.setStatus(restoredStatus);
        sr.setPreviousStatus(null);
        sr.setDeletedAt(null);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_SUPPLIER_RETURN")
                .entityType("supplier_return")
                .entityId(returnId)
                .details("Restored supplier return " + code + " as " + restoredStatus)
                .build());
    }

    @Transactional
    public void moveSupplierReturnToTrash(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived supplier return not found."));

        if ("Deleted".equals(sr.getStatus()) || sr.getDeletedAt() != null) {
            throw new BadRequestException("Supplier return is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(sr.getStatus())) {
            sr.setPreviousStatus(sr.getStatus());
        }
        sr.setStatus("Deleted");
        sr.setDeletedAt(OffsetDateTime.now());
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_SUPPLIER_RETURN")
                .entityType("supplier_return")
                .entityId(returnId)
                .details("Moved supplier return to Deleted Folder: " + code)
                .build());
    }

    @Transactional
    public void moveSupplierReturnToArchive(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier return not found."));

        if (!"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        sr.setStatus("Archived");
        sr.setDeletedAt(null);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_SUPPLIER_RETURN")
                .entityType("supplier_return")
                .entityId(returnId)
                .details("Moved supplier return from Deleted Folder to Archive: " + code)
                .build());
    }

    @Transactional
    public void permanentDeleteSupplierReturn(Long returnId, String actorUsername) {
        SupplierReturn sr = supplierReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted supplier return not found."));

        if (!"Deleted".equals(sr.getStatus()) && sr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (sr.getDeletedAt() == null) {
            sr.setDeletedAt(now);
        }
        sr.setStatus("Deleted");
        sr.setPurgedAt(now);
        supplierReturnRepository.save(sr);

        String code = formatSupplierReturnCode(returnId);
        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_SUPPLIER_RETURN")
                .entityType("supplier_return")
                .entityId(returnId)
                .details("Permanently deleted supplier return: " + code)
                .build());
    }

    private ArchivedSupplierReturnItemResponse toArchivedSupplierReturnResponse(
            SupplierReturn r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        int totalItems = 0;
        if (r.getItems() != null) {
            for (SupplierReturnItem item : r.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        return ArchivedSupplierReturnItemResponse.builder()
                .returnId(r.getReturnId())
                .returnCode(formatSupplierReturnCode(r.getReturnId()))
                .supplierName(r.getSupplier() != null ? r.getSupplier().getSupplierName() : "—")
                .totalItems(totalItems)
                .reason(r.getReason())
                .status(r.getStatus())
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private String formatSupplierReturnCode(Long returnId) {
        return String.format("SR-%06d", returnId);
    }

    // ──────────────────────────── CUSTOMER RETURNS ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedCustomerReturnItemResponse> listArchivedCustomerReturns(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        List<CustomerReturn> raw = "Archived".equals(normalizedStage)
                ? customerReturnRepository.findAllArchivedWithRelations()
                : customerReturnRepository.findAllDeletedWithRelations();

        List<CustomerReturn> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> {
                            String invoiceNumber = r.getSale() != null
                                    ? String.format("INV-%06d", r.getSale().getInvoiceId())
                                    : null;
                            return containsIgnoreCase(r.getRmaNumber(), query)
                                    || containsIgnoreCase(invoiceNumber, query)
                                    || containsIgnoreCase(r.getReturnType(), query)
                                    || containsIgnoreCase(r.getReason(), query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedCustomerReturnItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedCustomerReturnResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedCustomerReturnItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted customer return not found."));

        if (!"Archived".equals(cr.getStatus()) && !"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Customer return is already active.");
        }

        String restoredStatus;
        if (cr.getPreviousStatus() != null
                && !cr.getPreviousStatus().isBlank()
                && !"Archived".equalsIgnoreCase(cr.getPreviousStatus())
                && !"Deleted".equalsIgnoreCase(cr.getPreviousStatus())) {
            restoredStatus = cr.getPreviousStatus();
        } else if (stockEventRepository.existsByReferenceTypeAndReferenceId("CUSTOMER_RETURN", cr.getRmaNumber())
                || stockEventRepository.existsByReferenceTypeAndReferenceId("CUSTOMER_EXCHANGE", cr.getRmaNumber())) {
            restoredStatus = "Approved";
        } else {
            restoredStatus = "Pending";
        }

        cr.setStatus(restoredStatus);
        cr.setPreviousStatus(null);
        cr.setDeletedAt(null);
        customerReturnRepository.save(cr);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_CUSTOMER_RETURN")
                .entityType("customer_return")
                .entityId(returnId)
                .details("Restored customer return " + cr.getRmaNumber() + " as " + restoredStatus)
                .build());
    }

    @Transactional
    public void moveCustomerReturnToTrash(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived customer return not found."));

        if ("Deleted".equals(cr.getStatus()) || cr.getDeletedAt() != null) {
            throw new BadRequestException("Customer return is already in the Deleted Folder.");
        }

        if (!"Archived".equalsIgnoreCase(cr.getStatus())) {
            cr.setPreviousStatus(cr.getStatus());
        }
        cr.setStatus("Deleted");
        cr.setDeletedAt(OffsetDateTime.now());
        customerReturnRepository.save(cr);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_CUSTOMER_RETURN")
                .entityType("customer_return")
                .entityId(returnId)
                .details("Moved customer return to Deleted Folder: " + cr.getRmaNumber())
                .build());
    }

    @Transactional
    public void moveCustomerReturnToArchive(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted customer return not found."));

        if (!"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        cr.setStatus("Archived");
        cr.setDeletedAt(null);
        customerReturnRepository.save(cr);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_CUSTOMER_RETURN")
                .entityType("customer_return")
                .entityId(returnId)
                .details("Moved customer return from Deleted Folder to Archive: " + cr.getRmaNumber())
                .build());
    }

    @Transactional
    public void permanentDeleteCustomerReturn(Long returnId, String actorUsername) {
        CustomerReturn cr = customerReturnRepository.findByIdWithRelationsNotPurged(returnId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted customer return not found."));

        if (!"Deleted".equals(cr.getStatus()) && cr.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (cr.getDeletedAt() == null) {
            cr.setDeletedAt(now);
        }
        cr.setStatus("Deleted");
        cr.setPurgedAt(now);
        customerReturnRepository.save(cr);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_CUSTOMER_RETURN")
                .entityType("customer_return")
                .entityId(returnId)
                .details("Permanently deleted customer return: " + cr.getRmaNumber())
                .build());
    }

    private ArchivedCustomerReturnItemResponse toArchivedCustomerReturnResponse(
            CustomerReturn r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        int totalItems = 0;
        if (r.getItems() != null) {
            for (CustomerReturnItem item : r.getItems()) {
                totalItems += item.getQuantity() != null ? item.getQuantity() : 0;
            }
        }

        String invoiceNumber = r.getSale() != null
                ? String.format("INV-%06d", r.getSale().getInvoiceId())
                : "—";

        return ArchivedCustomerReturnItemResponse.builder()
                .returnId(r.getReturnId())
                .rmaNumber(r.getRmaNumber())
                .invoiceNumber(invoiceNumber)
                .returnType(r.getReturnType())
                .totalItems(totalItems)
                .refundAmount(r.getRefundAmount())
                .status(r.getStatus())
                .returnDate(r.getReturnDate())
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    // ──────────────────────────── SERVICES (MECHANICS) ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedMechanicItemResponse> listArchivedMechanics(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        Specification<Mechanic> mechSpec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isNull(root.get("purgedAt")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.or(
                        cb.isNotNull(root.get("deletedAt")),
                        cb.equal(root.get("status"), "Deleted")
                ));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.like(cb.lower(root.get("fullName")), pattern));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Specification<Product> serviceSpec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isService")));
            predicates.add(cb.isNull(root.get("purgedAt")));

            if ("Archived".equals(normalizedStage)) {
                predicates.add(cb.equal(root.get("status"), "Archived"));
                predicates.add(cb.isNull(root.get("deletedAt")));
            } else {
                predicates.add(cb.or(
                        cb.isNotNull(root.get("deletedAt")),
                        cb.equal(root.get("status"), "Deleted")
                ));
            }

            if (!query.isEmpty()) {
                String pattern = "%" + query + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("productName")), pattern),
                        cb.like(cb.lower(root.get("sku")), pattern)
                ));
            }

            return cb.and(predicates.toArray(Predicate[]::new));
        };

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedMechanicItemResponse> combined = new ArrayList<>();
        for (Mechanic m : mechanicRepository.findAll(mechSpec)) {
            combined.add(toArchivedMechanicResponse(m, normalizedStage, retentionDays, now));
        }
        for (Product s : productRepository.findAll(serviceSpec)) {
            combined.add(toArchivedServiceCatalogResponse(s, normalizedStage, retentionDays, now));
        }

        if ("Deleted".equals(normalizedStage)) {
            combined.sort((a, b) -> {
                OffsetDateTime da = a.getDeletedAt();
                OffsetDateTime db = b.getDeletedAt();
                if (da != null && db != null) {
                    int cmp = db.compareTo(da);
                    if (cmp != 0) return cmp;
                } else if (da != null) {
                    return -1;
                } else if (db != null) {
                    return 1;
                }
                return String.CASE_INSENSITIVE_ORDER.compare(
                        a.getFullName() == null ? "" : a.getFullName(),
                        b.getFullName() == null ? "" : b.getFullName()
                );
            });
        } else {
            combined.sort((a, b) -> String.CASE_INSENSITIVE_ORDER.compare(
                    a.getFullName() == null ? "" : a.getFullName(),
                    b.getFullName() == null ? "" : b.getFullName()
            ));
        }

        long totalItems = combined.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, combined.size());
        int toIndex = Math.min(fromIndex + safeSize, combined.size());

        return PagedResponse.<ArchivedMechanicItemResponse>builder()
                .items(combined.subList(fromIndex, toIndex))
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreServiceCatalogItem(Long serviceId, String actorUsername) {
        Product service = productRepository.findById(serviceId)
                .filter(p -> Boolean.TRUE.equals(p.getIsService()) && p.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted service not found."));

        if (!"Archived".equals(service.getStatus()) && !"Deleted".equals(service.getStatus())
                && service.getDeletedAt() == null) {
            throw new BadRequestException("Service is already active.");
        }

        service.setStatus("Active");
        service.setDeletedAt(null);
        productRepository.save(service);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_SERVICE")
                .entityType("service")
                .entityId(serviceId)
                .details("Restored service to active catalog: " + service.getProductName())
                .build());
    }

    @Transactional
    public void moveServiceCatalogItemToTrash(Long serviceId, String actorUsername) {
        Product service = productRepository.findById(serviceId)
                .filter(p -> Boolean.TRUE.equals(p.getIsService()) && p.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived service not found."));

        if ("Deleted".equals(service.getStatus()) || service.getDeletedAt() != null) {
            throw new BadRequestException("Service is already in the Deleted Folder.");
        }

        service.setStatus("Deleted");
        service.setDeletedAt(OffsetDateTime.now());
        productRepository.save(service);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_SERVICE")
                .entityType("service")
                .entityId(serviceId)
                .details("Moved service to Deleted Folder: " + service.getProductName())
                .build());
    }

    @Transactional
    public void moveServiceCatalogItemToArchive(Long serviceId, String actorUsername) {
        Product service = productRepository.findById(serviceId)
                .filter(p -> Boolean.TRUE.equals(p.getIsService()) && p.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted service not found."));

        if (!"Deleted".equals(service.getStatus()) && service.getDeletedAt() == null) {
            throw new BadRequestException("Only services in the Deleted Folder can be moved to Archive.");
        }

        service.setStatus("Archived");
        service.setDeletedAt(null);
        productRepository.save(service);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_SERVICE")
                .entityType("service")
                .entityId(serviceId)
                .details("Moved service from Deleted Folder to Archive: " + service.getProductName())
                .build());
    }

    @Transactional
    public void permanentDeleteServiceCatalogItem(Long serviceId, String actorUsername) {
        Product service = productRepository.findById(serviceId)
                .filter(p -> Boolean.TRUE.equals(p.getIsService()) && p.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted service not found."));

        if (!"Deleted".equals(service.getStatus()) && service.getDeletedAt() == null) {
            throw new BadRequestException("Only services in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (service.getDeletedAt() == null) {
            service.setDeletedAt(now);
        }
        service.setStatus("Deleted");
        service.setPurgedAt(now);
        productRepository.save(service);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_SERVICE")
                .entityType("service")
                .entityId(serviceId)
                .details("Permanently deleted service: " + service.getProductName())
                .build());
    }

    @Transactional
    public void restoreMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findById(mechanicId)
                .filter(m -> m.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted mechanic not found."));

        if (!"Archived".equals(mechanic.getStatus()) && !"Deleted".equals(mechanic.getStatus())
                && mechanic.getDeletedAt() == null) {
            throw new BadRequestException("Mechanic is already active.");
        }

        mechanic.setStatus("Active");
        mechanic.setDeletedAt(null);
        mechanicRepository.save(mechanic);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_MECHANIC")
                .entityType("mechanic")
                .entityId(mechanicId)
                .details("Restored mechanic to active: " + mechanic.getFullName())
                .build());
    }

    @Transactional
    public void moveMechanicToTrash(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findById(mechanicId)
                .filter(m -> m.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Archived mechanic not found."));

        if ("Deleted".equals(mechanic.getStatus()) || mechanic.getDeletedAt() != null) {
            throw new BadRequestException("Mechanic is already in the Deleted Folder.");
        }

        mechanic.setStatus("Deleted");
        mechanic.setDeletedAt(OffsetDateTime.now());
        mechanicRepository.save(mechanic);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_MECHANIC")
                .entityType("mechanic")
                .entityId(mechanicId)
                .details("Moved mechanic to Deleted Folder: " + mechanic.getFullName())
                .build());
    }

    @Transactional
    public void moveMechanicToArchive(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findById(mechanicId)
                .filter(m -> m.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted mechanic not found."));

        if (!"Deleted".equals(mechanic.getStatus()) && mechanic.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be moved to Archive.");
        }

        mechanic.setStatus("Archived");
        mechanic.setDeletedAt(null);
        mechanicRepository.save(mechanic);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_MECHANIC")
                .entityType("mechanic")
                .entityId(mechanicId)
                .details("Moved mechanic from Deleted Folder to Archive: " + mechanic.getFullName())
                .build());
    }

    @Transactional
    public void permanentDeleteMechanic(Long mechanicId, String actorUsername) {
        Mechanic mechanic = mechanicRepository.findById(mechanicId)
                .filter(m -> m.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted mechanic not found."));

        if (!"Deleted".equals(mechanic.getStatus()) && mechanic.getDeletedAt() == null) {
            throw new BadRequestException("Only items in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        if (mechanic.getDeletedAt() == null) {
            mechanic.setDeletedAt(now);
        }
        mechanic.setStatus("Deleted");
        mechanic.setPurgedAt(now);
        mechanicRepository.save(mechanic);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_MECHANIC")
                .entityType("mechanic")
                .entityId(mechanicId)
                .details("Permanently deleted mechanic: " + mechanic.getFullName())
                .build());
    }

    private ArchivedMechanicItemResponse toArchivedMechanicResponse(
            Mechanic m,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = m.getDeletedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedMechanicItemResponse.builder()
                .mechanicId(m.getMechanicId())
                .mechanicCode(String.format("MECH-%04d", m.getMechanicId()))
                .fullName(m.getFullName())
                .itemType("Mechanic")
                .defaultFee(null)
                .earningsAdjustment(m.getEarningsAdjustment())
                .status(m.getStatus())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private ArchivedMechanicItemResponse toArchivedServiceCatalogResponse(
            Product s,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = s.getDeletedAt() != null ? s.getDeletedAt() : s.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedMechanicItemResponse.builder()
                .mechanicId(s.getProductId())
                .mechanicCode(s.getSku())
                .fullName(s.getProductName())
                .itemType("Service")
                .defaultFee(s.getPosPrice())
                .earningsAdjustment(null)
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private ArchivedInventoryItemResponse toArchivedInventoryResponse(
            Inventory inv,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        Product p = inv.getProduct();
        OffsetDateTime effectiveDeletedAt = inv.getDeletedAt() != null ? inv.getDeletedAt() : inv.getUpdatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedInventoryItemResponse.builder()
                .inventoryId(inv.getInventoryId())
                .productId(p.getProductId())
                .productName(p.getProductName())
                .sku(p.getSku())
                .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : "Uncategorized")
                .supplierName(p.getSupplier() != null ? p.getSupplier().getSupplierName() : null)
                .quantity(inv.getQuantity())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .status(inv.getStatus())
                .updatedAt(inv.getUpdatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    // ──────────────────────────── USERS ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedUserItemResponse> listArchivedUsers(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        List<User> raw = "Archived".equals(normalizedStage)
                ? userRepository.findAllArchivedWithRole()
                : userRepository.findAllDeletedWithRole();

        List<User> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(u -> {
                            String code = formatUserCode(u);
                            String roleName = u.getRole() != null ? u.getRole().getRoleName() : null;
                            return containsIgnoreCase(code, query)
                                    || containsIgnoreCase(u.getUsername(), query)
                                    || containsIgnoreCase(u.getFullName(), query)
                                    || containsIgnoreCase(u.getEmail(), query)
                                    || containsIgnoreCase(roleName, query);
                        })
                        .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedUserItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(u -> toArchivedUserResponse(u, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedUserItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted user not found."));

        if (Boolean.TRUE.equals(user.getIsActive()) && user.getDeletedAt() == null) {
            throw new BadRequestException("User is already active.");
        }

        if (user.getRole() != null
                && (!Boolean.TRUE.equals(user.getRole().getIsActive())
                || user.getRole().getDeletedAt() != null
                || user.getRole().getPurgedAt() != null)) {
            throw new BadRequestException(
                    "Cannot restore user because their assigned role '"
                            + user.getRole().getRoleName()
                            + "' is archived or deleted. Restore the role first."
            );
        }

        userRepository.findLiveByUsernameIgnoreCase(user.getUsername()).ifPresent(existing -> {
            if (!existing.getUserId().equals(user.getUserId())) {
                throw new DuplicateResourceException(
                        "Cannot restore user: username '" + user.getUsername() + "' is already used by another account."
                );
            }
        });

        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            userRepository.findLiveByEmailIgnoreCase(user.getEmail()).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException(
                            "Cannot restore user: email '" + user.getEmail() + "' is already used by another account."
                    );
                }
            });
        }

        user.setIsActive(true);
        user.setDeletedAt(null);
        user.setIsLocked(false);
        user.setFailedAttempts(0);
        userRepository.save(user);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_USER")
                .entityType("user")
                .entityId(userId)
                .details("Restored user account: " + user.getUsername() + " (" + user.getFullName() + ")")
                .build());
    }

    @Transactional
    public void moveUserToTrash(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived user not found."));

        if (user.getDeletedAt() != null) {
            throw new BadRequestException("User is already in the Deleted Folder.");
        }

        user.setIsActive(false);
        user.setDeletedAt(OffsetDateTime.now());
        user.setCurrentSessionToken(null);
        user.setSessionLastActive(null);
        user.setSessionDeviceInfo(null);
        userRepository.save(user);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_USER")
                .entityType("user")
                .entityId(userId)
                .details("Moved user to Deleted Folder: " + user.getUsername())
                .build());
    }

    @Transactional
    public void moveUserToArchive(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted user not found."));

        if (user.getDeletedAt() == null) {
            throw new BadRequestException("Only users in the Deleted Folder can be moved to Archive.");
        }

        userRepository.findLiveByUsernameIgnoreCase(user.getUsername()).ifPresent(existing -> {
            if (!existing.getUserId().equals(user.getUserId())) {
                throw new DuplicateResourceException(
                        "Cannot move user to Archive: username '" + user.getUsername() + "' is already used by another account."
                );
            }
        });

        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            userRepository.findLiveByEmailIgnoreCase(user.getEmail()).ifPresent(existing -> {
                if (!existing.getUserId().equals(user.getUserId())) {
                    throw new DuplicateResourceException(
                            "Cannot move user to Archive: email '" + user.getEmail() + "' is already used by another account."
                    );
                }
            });
        }

        user.setIsActive(false);
        user.setDeletedAt(null);
        userRepository.save(user);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_USER")
                .entityType("user")
                .entityId(userId)
                .details("Moved user from Deleted Folder to Archive: " + user.getUsername())
                .build());
    }

    @Transactional
    public void permanentDeleteUser(Long userId, String actorUsername) {
        User user = userRepository.findByIdNotPurgedWithRole(userId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted user not found."));

        if (user.getDeletedAt() == null) {
            throw new BadRequestException("Only users in the Deleted Folder can be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        user.setIsActive(false);
        user.setPurgedAt(now);
        userRepository.save(user);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_USER")
                .entityType("user")
                .entityId(userId)
                .details("Permanently deleted user account: " + user.getUsername())
                .build());
    }

    private ArchivedUserItemResponse toArchivedUserResponse(
            User u,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = u.getDeletedAt() != null ? u.getDeletedAt() : u.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        return ArchivedUserItemResponse.builder()
                .userId(u.getUserId())
                .userCode(formatUserCode(u))
                .username(u.getUsername())
                .fullName(u.getFullName())
                .email(u.getEmail())
                .roleName(u.getRole() != null ? u.getRole().getRoleName() : "—")
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .createdAt(u.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private String formatUserCode(User u) {
        if (u.getEmployeeCode() != null && !u.getEmployeeCode().isBlank()) {
            return u.getEmployeeCode().trim();
        }
        return String.format("USR-%03d", u.getUserId());
    }

    // ──────────────────────────── ROLES ────────────────────────────

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedRoleItemResponse> listArchivedRoles(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = normalizeStage(stage);
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase();
        int retentionDays = readRetentionDays();

        List<Role> raw = "Archived".equals(normalizedStage)
                ? roleRepository.findAllArchivedWithPermissions()
                : roleRepository.findAllDeletedWithPermissions();

        List<Role> filtered = query.isEmpty()
                ? raw
                : raw.stream()
                        .filter(r -> containsIgnoreCase(r.getRoleName(), query)
                                || containsIgnoreCase(r.getDescription(), query))
                        .toList();

        long totalItems = filtered.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int fromIndex = Math.min((safePage - 1) * safeSize, filtered.size());
        int toIndex = Math.min(fromIndex + safeSize, filtered.size());

        OffsetDateTime now = OffsetDateTime.now();
        List<ArchivedRoleItemResponse> items = filtered.subList(fromIndex, toIndex).stream()
                .map(r -> toArchivedRoleResponse(r, normalizedStage, retentionDays, now))
                .toList();

        return PagedResponse.<ArchivedRoleItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .build();
    }

    @Transactional
    public void restoreRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived or deleted role not found."));

        if (Boolean.TRUE.equals(role.getIsActive()) && role.getDeletedAt() == null) {
            throw new BadRequestException("Role is already active.");
        }

        role.setIsActive(true);
        role.setDeletedAt(null);
        roleRepository.save(role);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("RESTORE_ROLE")
                .entityType("role")
                .entityId(roleId)
                .details("Restored role: " + role.getRoleName())
                .build());
    }

    @Transactional
    public void moveRoleToTrash(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Archived role not found."));

        if (role.getDeletedAt() != null) {
            throw new BadRequestException("Role is already in the Deleted Folder.");
        }
        if ("Administrator".equalsIgnoreCase(role.getRoleName())) {
            throw new BadRequestException("Administrator role cannot be moved to Deleted Folder.");
        }

        role.setIsActive(false);
        role.setDeletedAt(OffsetDateTime.now());
        roleRepository.save(role);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("TRASH_ROLE")
                .entityType("role")
                .entityId(roleId)
                .details("Moved role to Deleted Folder: " + role.getRoleName())
                .build());
    }

    @Transactional
    public void moveRoleToArchive(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted role not found."));

        if (role.getDeletedAt() == null) {
            throw new BadRequestException("Only roles in the Deleted Folder can be moved to Archive.");
        }

        role.setIsActive(false);
        role.setDeletedAt(null);
        roleRepository.save(role);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("ARCHIVE_ROLE")
                .entityType("role")
                .entityId(roleId)
                .details("Moved role from Deleted Folder to Archive: " + role.getRoleName())
                .build());
    }

    @Transactional
    public void permanentDeleteRole(Long roleId, String actorUsername) {
        Role role = roleRepository.findByIdNotPurgedWithPermissions(roleId)
                .orElseThrow(() -> new ResourceNotFoundException("Deleted role not found."));

        if (role.getDeletedAt() == null) {
            throw new BadRequestException("Only roles in the Deleted Folder can be permanently deleted.");
        }
        if ("Administrator".equalsIgnoreCase(role.getRoleName())) {
            throw new BadRequestException("Administrator role cannot be permanently deleted.");
        }

        OffsetDateTime now = OffsetDateTime.now();
        role.setIsActive(false);
        role.setPurgedAt(now);
        roleRepository.save(role);

        auditLogRepository.save(AuditLog.builder()
                .user(resolveActor(actorUsername))
                .action("PERMANENT_DELETE_ROLE")
                .entityType("role")
                .entityId(roleId)
                .details("Permanently deleted role: " + role.getRoleName())
                .build());
    }

    private ArchivedRoleItemResponse toArchivedRoleResponse(
            Role r,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = r.getDeletedAt() != null ? r.getDeletedAt() : r.getCreatedAt();
        Long daysRemaining = null;
        LocalDate scheduledDeleteDate = null;

        if ("Deleted".equals(stage) && retentionDays > 0 && effectiveDeletedAt != null) {
            OffsetDateTime scheduledAt = effectiveDeletedAt.plusDays(retentionDays);
            long secondsLeft = Duration.between(now, scheduledAt).getSeconds();
            daysRemaining = secondsLeft <= 0 ? 0L : (long) Math.ceil(secondsLeft / 86400.0);
            scheduledDeleteDate = scheduledAt.toLocalDate();
        }

        int canonicalPermissionCount = r.getPermissions() == null ? 0
                : (int) r.getPermissions().stream()
                .filter(p -> PermissionCatalog.isCanonical(p.getModuleName(), p.getActionName()))
                .count();

        return ArchivedRoleItemResponse.builder()
                .roleId(r.getRoleId())
                .roleName(r.getRoleName())
                .description(r.getDescription())
                .permissionCount(canonicalPermissionCount)
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .createdAt(r.getCreatedAt())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(daysRemaining)
                .scheduledDeleteDate(scheduledDeleteDate)
                .build();
    }

    private int readRetentionDays() {
        return systemSettingRepository.findById(RETENTION_SETTING_KEY)
                .map(SystemSetting::getSettingValue)
                .map(val -> {
                    try {
                        return Math.max(0, Integer.parseInt(val.trim()));
                    } catch (NumberFormatException ex) {
                        return DEFAULT_RETENTION_DAYS;
                    }
                })
                .orElse(DEFAULT_RETENTION_DAYS);
    }

    private String normalizeStage(String raw) {
        if (raw == null || raw.isBlank() || "Archived".equalsIgnoreCase(raw.trim())) {
            return "Archived";
        }
        if ("Deleted".equalsIgnoreCase(raw.trim())) {
            return "Deleted";
        }
        throw new BadRequestException("Invalid archive stage. Must be 'Archived' or 'Deleted'.");
    }

    private User resolveActor(String actorUsername) {
        return actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
    }
}

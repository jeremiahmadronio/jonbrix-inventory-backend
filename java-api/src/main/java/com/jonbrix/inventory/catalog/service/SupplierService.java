package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.dto.SupplierDetailsResponse;
import com.jonbrix.inventory.catalog.dto.SupplierProductSummary;
import com.jonbrix.inventory.catalog.dto.SupplierRequest;
import com.jonbrix.inventory.catalog.dto.SupplierResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class SupplierService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

    @Transactional(readOnly = true)
    public List<SupplierResponse> listSuppliers() {
        Map<Long, Long> productCounts = new HashMap<>();
        for (Object[] row : productRepository.countActiveProductsBySupplier()) {
            if (row[0] != null && row[1] != null) {
                productCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }

        return supplierRepository.findAllActive().stream()
                .map(s -> toResponse(s, productCounts.getOrDefault(s.getSupplierId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public SupplierDetailsResponse getSupplierDetails(Long supplierId) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null && s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        List<SupplierProductSummary> products = productRepository.findActiveBySupplierId(supplierId)
                .stream()
                .map(this::toProductSummary)
                .toList();

        return SupplierDetailsResponse.builder()
                .supplierId(supplier.getSupplierId())
                .supplierName(supplier.getSupplierName())
                .address(supplier.getAddress())
                .email(supplier.getEmail())
                .contactNumber(supplier.getContactNumber())
                .status(supplier.getStatus())
                .productCount(products.size())
                .createdAt(supplier.getCreatedAt())
                .products(products)
                .build();
    }

    @Transactional
    public SupplierResponse createSupplier(SupplierRequest request, String actorUsername) {
        String name = request.getSupplierName().trim();
        if (supplierRepository.existsActiveByNameIgnoreCase(name)) {
            throw new DuplicateResourceException("A supplier named '" + name + "' already exists.");
        }

        String normalizedContact = normalizePhMobile(request.getContactNumber());
        String normalizedEmail = normalizeEmail(request.getEmail());
        String status = normalizeStatus(request.getStatus());
        Supplier supplier = Supplier.builder()
                .supplierName(name)
                .address(trimToNull(request.getAddress()))
                .email(normalizedEmail)
                .contactNumber(normalizedContact)
                .status(status)
                .build();

        Supplier saved = supplierRepository.save(supplier);
        recordAudit(actorUsername, "CREATE_SUPPLIER", saved.getSupplierId(),
                "Created supplier: " + saved.getSupplierName());
        return toResponse(saved, 0L);
    }

    @Transactional
    public SupplierResponse updateSupplier(Long supplierId, SupplierRequest request, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null && s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        String name = request.getSupplierName().trim();
        if (supplierRepository.existsActiveByNameIgnoreCaseAndIdNot(name, supplierId)) {
            throw new DuplicateResourceException("A supplier named '" + name + "' already exists.");
        }

        supplier.setSupplierName(name);
        supplier.setAddress(trimToNull(request.getAddress()));
        supplier.setEmail(normalizeEmail(request.getEmail()));
        supplier.setContactNumber(normalizePhMobile(request.getContactNumber()));
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            supplier.setStatus(normalizeStatus(request.getStatus()));
        }

        Supplier updated = supplierRepository.save(supplier);
        recordAudit(actorUsername, "UPDATE_SUPPLIER", supplierId,
                "Updated supplier: " + updated.getSupplierName());

        long count = 0L;
        for (Object[] row : productRepository.countActiveProductsBySupplier()) {
            if (row[0] != null && ((Number) row[0]).longValue() == supplierId) {
                count = ((Number) row[1]).longValue();
                break;
            }
        }
        return toResponse(updated, count);
    }

    @Transactional
    public void archiveSupplier(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null && s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        if ("Archived".equalsIgnoreCase(supplier.getStatus())) {
            throw new BadRequestException("Supplier is already archived.");
        }

        supplier.setStatus("Archived");
        supplierRepository.save(supplier);
        recordAudit(actorUsername, "ARCHIVE_SUPPLIER", supplierId,
                "Archived supplier: " + supplier.getSupplierName());
    }

    @Transactional
    public void moveToTrash(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null && s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        supplier.setStatus("Deleted");
        supplier.setDeletedAt(OffsetDateTime.now());
        supplierRepository.save(supplier);
        recordAudit(actorUsername, "TRASH_SUPPLIER", supplierId,
                "Moved supplier to trash: " + supplier.getSupplierName());
    }

    private String normalizePhMobile(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return null;
        }
        if (digits.length() == 11 && digits.startsWith("09")) {
            return digits;
        }
        throw new BadRequestException(
                "Contact number must be an 11-digit PH mobile number (e.g. 09XXXXXXXXX)."
        );
    }

    private String normalizeEmail(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        if (!EMAIL_PATTERN.matcher(trimmed).matches()) {
            throw new BadRequestException("Please enter a valid email address (e.g. contact@supplier.com).");
        }
        return trimmed;
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String normalizeStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Active";
        }
        String trimmed = raw.trim();
        if ("Active".equalsIgnoreCase(trimmed)) {
            return "Active";
        }
        if ("Inactive".equalsIgnoreCase(trimmed)) {
            return "Inactive";
        }
        throw new BadRequestException("Status must be either Active or Inactive.");
    }

    private SupplierResponse toResponse(Supplier s, long productCount) {
        return SupplierResponse.builder()
                .supplierId(s.getSupplierId())
                .supplierName(s.getSupplierName())
                .address(s.getAddress())
                .email(s.getEmail())
                .contactNumber(s.getContactNumber())
                .status(s.getStatus())
                .productCount(productCount)
                .createdAt(s.getCreatedAt())
                .build();
    }

    private SupplierProductSummary toProductSummary(Product p) {
        return SupplierProductSummary.builder()
                .productId(p.getProductId())
                .sku(p.getSku())
                .productName(p.getProductName())
                .categoryName(p.getCategory() != null ? p.getCategory().getCategoryName() : null)
                .specificCategoryName(
                        p.getSpecificCategory() != null ? p.getSpecificCategory().getName() : null
                )
                .unitPrice(p.getUnitPrice())
                .posPrice(p.getPosPrice())
                .unitOfMeasurement(p.getUnitOfMeasurement())
                .status(p.getStatus())
                .build();
    }

    private void recordAudit(String actorUsername, String action, Long entityId, String details) {
        User actor = actorUsername == null ? null
                : userRepository.findActiveByUsernameIgnoreCase(actorUsername).orElse(null);
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType("supplier")
                .entityId(entityId)
                .details(details)
                .build());
    }
}

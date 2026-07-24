package com.jonbrix.inventory.catalog.service;

import com.jonbrix.inventory.catalog.dto.SupplierDetailsResponse;
import com.jonbrix.inventory.catalog.dto.SupplierPageResponse;
import com.jonbrix.inventory.catalog.dto.SupplierProductSummary;
import com.jonbrix.inventory.catalog.dto.SupplierRequest;
import com.jonbrix.inventory.catalog.dto.SupplierResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.DuplicateResourceException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Supplier management: paged listing with summary counts, details with linked
 * products, create/update with contact validation, and the archive/trash
 * transitions. Audit-log writing is delegated to the shared {@link AuditRecorder}.
 */
@Service
@RequiredArgsConstructor
public class SupplierService {

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");

    private final SupplierRepository supplierRepository;
    private final ProductRepository productRepository;
    private final AuditRecorder auditRecorder;

    /**
     * Lists suppliers with summary counts and optional status/search filters. Because
     * address/email/contact are AES-encrypted at rest, a text search filters the
     * decrypted values in memory before paging.
     *
     * @return the supplier page plus summary counts
     */
    @Transactional(readOnly = true)
    public SupplierPageResponse listSuppliers(int page, int size, String status, String search) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String statusFilter = normalizeStatusFilter(status);
        String query = search == null ? "" : search.trim().toLowerCase();

        Map<Long, Long> productCounts = loadProductCounts();

        long totalSuppliers = supplierRepository.countAllNonArchived();
        long activeSuppliers = supplierRepository.countByStatusNonDeleted("Active");
        long inactiveSuppliers = supplierRepository.countByStatusNonDeleted("Inactive");
        long totalLinkedProducts = productCounts.values().stream()
                .mapToLong(Long::longValue)
                .sum();

        SupplierPageResponse.Summary summary = SupplierPageResponse.Summary.builder()
                .totalSuppliers(totalSuppliers)
                .activeSuppliers(activeSuppliers)
                .inactiveSuppliers(inactiveSuppliers)
                .totalLinkedProducts(totalLinkedProducts)
                .build();

        if (query.isEmpty()) {
            PageRequest pageable = PageRequest.of(safePage - 1, safeSize);
            Page<Supplier> result = statusFilter == null
                    ? supplierRepository.findPageNonArchived(pageable)
                    : supplierRepository.findPageByStatus(statusFilter, pageable);
            int totalPages = Math.max(1, result.getTotalPages());
            List<SupplierResponse> items = result.getContent().stream()
                    .map(s -> toResponse(s, productCounts.getOrDefault(s.getSupplierId(), 0L)))
                    .toList();

            return SupplierPageResponse.builder()
                    .items(items)
                    .page(safePage)
                    .size(safeSize)
                    .totalItems(result.getTotalElements())
                    .totalPages(totalPages)
                    .summary(summary)
                    .build();
        }

        // Address, email, and contact number are AES-encrypted at rest,
        // so search matches across decrypted fields before slicing the page.
        List<Supplier> source = statusFilter == null
                ? supplierRepository.findAllActive()
                : supplierRepository.findListByStatus(statusFilter);
        List<Supplier> matched = source.stream()
                .filter(s -> matchesQuery(s, query))
                .toList();

        long totalItems = matched.size();
        int totalPages = Math.max(1, (int) Math.ceil((double) totalItems / safeSize));
        int clampedPage = Math.min(safePage, totalPages);
        int fromIndex = (clampedPage - 1) * safeSize;
        int toIndex = Math.min(fromIndex + safeSize, matched.size());

        List<SupplierResponse> items = fromIndex >= matched.size()
                ? List.of()
                : matched.subList(fromIndex, toIndex).stream()
                        .map(s -> toResponse(s, productCounts.getOrDefault(s.getSupplierId(), 0L)))
                        .toList();

        return SupplierPageResponse.builder()
                .items(items)
                .page(clampedPage)
                .size(safeSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .summary(summary)
                .build();
    }

    /** Lists active suppliers as lightweight options for selection fields. */
    @Transactional(readOnly = true)
    public List<SupplierResponse> listActiveOptions() {
        return supplierRepository.findAllActiveOnly().stream()
                .map(s -> toResponse(s, 0L))
                .toList();
    }

    private Map<Long, Long> loadProductCounts() {
        Map<Long, Long> productCounts = new HashMap<>();
        for (Object[] row : productRepository.countActiveProductsBySupplier()) {
            if (row[0] != null && row[1] != null) {
                productCounts.put(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            }
        }
        return productCounts;
    }

    private String normalizeStatusFilter(String raw) {
        if (raw == null || raw.isBlank() || "ALL".equalsIgnoreCase(raw.trim())) {
            return null;
        }
        String trimmed = raw.trim();
        if ("Active".equalsIgnoreCase(trimmed)) {
            return "Active";
        }
        if ("Inactive".equalsIgnoreCase(trimmed)) {
            return "Inactive";
        }
        throw new BadRequestException("Invalid status filter. Use All, Active, or Inactive.");
    }

    private boolean matchesQuery(Supplier s, String query) {
        return (s.getSupplierName() != null && s.getSupplierName().toLowerCase().contains(query))
                || (s.getEmail() != null && s.getEmail().toLowerCase().contains(query))
                || (s.getContactNumber() != null && s.getContactNumber().toLowerCase().contains(query))
                || (s.getAddress() != null && s.getAddress().toLowerCase().contains(query));
    }

    /**
     * Returns a supplier's details together with its currently linked products.
     *
     * @return the supplier details
     */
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

    /**
     * Creates a supplier after validating the contact number and email.
     *
     * @return the created supplier
     */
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
        auditRecorder.recordByActor(actorUsername, "CREATE_SUPPLIER", "supplier", saved.getSupplierId(),
                "Created supplier: " + saved.getSupplierName());
        return toResponse(saved, 0L);
    }

    /**
     * Updates a supplier's editable fields after validating the contact number and email.
     *
     * @return the updated supplier
     */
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
        auditRecorder.recordByActor(actorUsername, "UPDATE_SUPPLIER", "supplier", supplierId,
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

    /** Archives a supplier. */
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
        auditRecorder.recordByActor(actorUsername, "ARCHIVE_SUPPLIER", "supplier", supplierId,
                "Archived supplier: " + supplier.getSupplierName());
    }

    /** Moves a supplier to the Deleted Folder. */
    @Transactional
    public void moveToTrash(Long supplierId, String actorUsername) {
        Supplier supplier = supplierRepository.findById(supplierId)
                .filter(s -> s.getDeletedAt() == null && s.getPurgedAt() == null)
                .orElseThrow(() -> new ResourceNotFoundException("Supplier not found."));

        supplier.setStatus("Deleted");
        supplier.setDeletedAt(OffsetDateTime.now());
        supplierRepository.save(supplier);
        auditRecorder.recordByActor(actorUsername, "TRASH_SUPPLIER", "supplier", supplierId,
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
}

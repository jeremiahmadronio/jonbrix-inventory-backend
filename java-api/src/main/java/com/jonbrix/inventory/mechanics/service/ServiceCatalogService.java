package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.repository.CategoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.mechanics.dto.ServiceItemRequest;
import com.jonbrix.inventory.mechanics.dto.ServiceItemResponse;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Manages the service catalog: the services offered by the shop, modelled as
 * {@code isService} products under a dedicated "Services" category. Handles
 * listing, create/update, archive/trash, and service SKU generation.
 */
@Service
@RequiredArgsConstructor
public class ServiceCatalogService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String SERVICES_CATEGORY_NAME = "Services";

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final AuditRecorder auditRecorder;

    /** Lists services with optional status/search filters. */
    @Transactional(readOnly = true)
    public PagedResponse<ServiceItemResponse> listServices(
            int page,
            int size,
            boolean includeInactive,
            String search
    ) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        String query = search == null ? "" : search.trim().toLowerCase(Locale.ENGLISH);

        Specification<Product> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isService")));
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));

            if (!includeInactive) {
                predicates.add(cb.equal(root.get("status"), "Active"));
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

        PageRequest pageable = PageRequest.of(
                safePage - 1,
                safeSize,
                Sort.by(Sort.Order.asc("productName"))
        );

        Page<Product> result = productRepository.findAll(spec, pageable);
        List<ServiceItemResponse> items = result.getContent().stream()
                .map(this::toResponse)
                .toList();

        return PagedResponse.<ServiceItemResponse>builder()
                .items(items)
                .page(safePage)
                .size(safeSize)
                .totalItems(result.getTotalElements())
                .totalPages(Math.max(1, result.getTotalPages()))
                .build();
    }

    /** Creates a new service (an {@code isService} product) under the Services category. */
    @Transactional
    public ServiceItemResponse createService(ServiceItemRequest request, String actorUsername) {
        String name = normalizeName(request.getServiceName());
        String status = normalizeStatus(request.getStatus());
        BigDecimal fee = request.getDefaultFee().setScale(2, RoundingMode.HALF_UP);

        if (existsServiceWithName(name, null)) {
            throw new BadRequestException("A service with this name already exists.");
        }

        Category servicesCategory = categoryRepository.findByCategoryNameIgnoreCase(SERVICES_CATEGORY_NAME)
                .orElseGet(() -> categoryRepository.save(Category.builder()
                        .categoryName(SERVICES_CATEGORY_NAME)
                        .build()));

        Product serviceProduct = Product.builder()
                .sku(generateServiceSku(name))
                .productName(name)
                .category(servicesCategory)
                .supplier(null)
                .unitPrice(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .posPrice(fee)
                .unitOfMeasurement("Job")
                .isService(true)
                .status(status)
                .build();

        Product saved = productRepository.save(serviceProduct);
        auditRecorder.recordByActor(actorUsername, "CREATE", "Service", null,
                "Added service '" + saved.getProductName() + "' (₱" + fee + ")");

        return toResponse(saved);
    }

    /** Updates an existing service's name, default fee, and status. */
    @Transactional
    public ServiceItemResponse updateService(Long serviceId, ServiceItemRequest request, String actorUsername) {
        Product service = findActiveService(serviceId);
        String name = normalizeName(request.getServiceName());
        String status = normalizeStatus(request.getStatus());
        BigDecimal fee = request.getDefaultFee().setScale(2, RoundingMode.HALF_UP);

        if (existsServiceWithName(name, serviceId)) {
            throw new BadRequestException("Another service with this name already exists.");
        }

        service.setProductName(name);
        service.setPosPrice(fee);
        service.setStatus(status);
        Product saved = productRepository.save(service);

        auditRecorder.recordByActor(actorUsername, "UPDATE", "Service", null,
                "Updated service '" + saved.getProductName() + "' (₱" + fee + ", " + status + ")");

        return toResponse(saved);
    }

    /** Moves a service to the Archived state. */
    @Transactional
    public void archiveService(Long serviceId, String actorUsername) {
        Product service = findActiveService(serviceId);
        service.setStatus("Archived");
        productRepository.save(service);

        auditRecorder.recordByActor(actorUsername, "ARCHIVE", "Service", null,
                "Archived service '" + service.getProductName() + "'");
    }

    /** Moves a service to Trash (soft delete). */
    @Transactional
    public void trashService(Long serviceId, String actorUsername) {
        Product service = findActiveService(serviceId);
        service.setDeletedAt(OffsetDateTime.now());
        productRepository.save(service);

        auditRecorder.recordByActor(actorUsername, "DELETE", "Service", null,
                "Moved service '" + service.getProductName() + "' to trash");
    }

    /** Loads an active, non-archived service by id or throws. */
    private Product findActiveService(Long serviceId) {
        Product p = productRepository.findActiveByIdWithRelations(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found."));
        if (!Boolean.TRUE.equals(p.getIsService()) || "Archived".equalsIgnoreCase(p.getStatus())) {
            throw new ResourceNotFoundException("Service not found.");
        }
        return p;
    }

    /** Checks whether another active service already uses the given name. */
    private boolean existsServiceWithName(String name, Long excludeId) {
        Specification<Product> spec = (root, cq, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.isTrue(root.get("isService")));
            predicates.add(cb.isNull(root.get("deletedAt")));
            predicates.add(cb.isNull(root.get("purgedAt")));
            predicates.add(cb.notEqual(root.get("status"), "Archived"));
            predicates.add(cb.equal(cb.lower(root.get("productName")), name.toLowerCase(Locale.ENGLISH)));
            if (excludeId != null) {
                predicates.add(cb.notEqual(root.get("productId"), excludeId));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return productRepository.count(spec) > 0;
    }

    /** Generates a unique {@code SRV-} SKU derived from the service name. */
    private String generateServiceSku(String name) {
        String clean = name.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ENGLISH);
        String prefix = clean.length() >= 4 ? clean.substring(0, 4) : (clean + "SERV").substring(0, 4);
        for (int attempt = 0; attempt < 20; attempt++) {
            int digits = 1000 + RANDOM.nextInt(9000);
            String candidate = "SRV-" + prefix + "-" + digits;
            if (!productRepository.existsBySkuIgnoreCaseAndDeletedAtIsNullAndPurgedAtIsNull(candidate)) {
                return candidate;
            }
        }
        return "SRV-" + System.currentTimeMillis();
    }

    /** Maps a service product to its API response shape. */
    private ServiceItemResponse toResponse(Product p) {
        return ServiceItemResponse.builder()
                .serviceId(p.getProductId())
                .sku(p.getSku())
                .serviceName(p.getProductName())
                .defaultFee(p.getPosPrice() != null
                        ? p.getPosPrice().setScale(2, RoundingMode.HALF_UP)
                        : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                .status(p.getStatus())
                .createdAt(p.getCreatedAt())
                .build();
    }

    /** Validates and trims a service name. */
    private String normalizeName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new BadRequestException("Service name is required.");
        }
        String trimmed = raw.trim().replaceAll("\\s+", " ");
        if (trimmed.length() > 80) {
            throw new BadRequestException("Service name must be at most 80 characters.");
        }
        return trimmed;
    }

    /** Normalises a status to Active/Inactive, defaulting to Active when blank. */
    private String normalizeStatus(String raw) {
        if (raw == null) return "Active";
        if ("Active".equalsIgnoreCase(raw.trim())) return "Active";
        if ("Inactive".equalsIgnoreCase(raw.trim())) return "Inactive";
        throw new BadRequestException("Status must be either Active or Inactive.");
    }
}

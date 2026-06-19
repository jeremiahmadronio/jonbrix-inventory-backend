package com.jonbrix.inventory.mechanics.service;

import com.jonbrix.inventory.auth.model.User;
import com.jonbrix.inventory.auth.repository.UserRepository;
import com.jonbrix.inventory.catalog.model.Category;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.repository.CategoryRepository;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.mechanics.dto.ServiceItemRequest;
import com.jonbrix.inventory.mechanics.dto.ServiceItemResponse;
import com.jonbrix.inventory.shared.audit.model.AuditLog;
import com.jonbrix.inventory.shared.audit.repository.AuditLogRepository;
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

@Service
@RequiredArgsConstructor
public class ServiceCatalogService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String SERVICES_CATEGORY_NAME = "Services";

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final UserRepository userRepository;
    private final AuditLogRepository auditLogRepository;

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
        recordAudit(actorUsername, "CREATE", "Service",
                "Added service '" + saved.getProductName() + "' (₱" + fee + ")");

        return toResponse(saved);
    }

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

        recordAudit(actorUsername, "UPDATE", "Service",
                "Updated service '" + saved.getProductName() + "' (₱" + fee + ", " + status + ")");

        return toResponse(saved);
    }

    @Transactional
    public void archiveService(Long serviceId, String actorUsername) {
        Product service = findActiveService(serviceId);
        service.setStatus("Archived");
        productRepository.save(service);

        recordAudit(actorUsername, "ARCHIVE", "Service",
                "Archived service '" + service.getProductName() + "'");
    }

    @Transactional
    public void trashService(Long serviceId, String actorUsername) {
        Product service = findActiveService(serviceId);
        service.setDeletedAt(OffsetDateTime.now());
        productRepository.save(service);

        recordAudit(actorUsername, "DELETE", "Service",
                "Moved service '" + service.getProductName() + "' to trash");
    }

    private Product findActiveService(Long serviceId) {
        Product p = productRepository.findActiveByIdWithRelations(serviceId)
                .orElseThrow(() -> new ResourceNotFoundException("Service not found."));
        if (!Boolean.TRUE.equals(p.getIsService()) || "Archived".equalsIgnoreCase(p.getStatus())) {
            throw new ResourceNotFoundException("Service not found.");
        }
        return p;
    }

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

    private String normalizeStatus(String raw) {
        if (raw == null) return "Active";
        if ("Active".equalsIgnoreCase(raw.trim())) return "Active";
        if ("Inactive".equalsIgnoreCase(raw.trim())) return "Inactive";
        throw new BadRequestException("Status must be either Active or Inactive.");
    }

    private void recordAudit(String username, String action, String entityType, String details) {
        User actor = username == null
                ? null
                : userRepository.findActiveByUsernameIgnoreCase(username).orElse(null);
        auditLogRepository.save(AuditLog.builder()
                .user(actor)
                .action(action)
                .entityType(entityType)
                .details(details)
                .build());
    }
}

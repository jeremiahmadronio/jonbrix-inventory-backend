package com.jonbrix.inventory.archive.service;

import com.jonbrix.inventory.archive.dto.ArchivedMechanicItemResponse;
import com.jonbrix.inventory.catalog.model.Product;
import com.jonbrix.inventory.catalog.repository.ProductRepository;
import com.jonbrix.inventory.mechanics.model.Mechanic;
import com.jonbrix.inventory.mechanics.repository.MechanicRepository;
import com.jonbrix.inventory.shared.audit.service.AuditRecorder;
import com.jonbrix.inventory.shared.dto.PagedResponse;
import com.jonbrix.inventory.shared.exception.BadRequestException;
import com.jonbrix.inventory.shared.exception.ResourceNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Archive lifecycle for mechanics and the service catalog (service-type products).
 * The list view merges both sources into a single ordered page.
 */
@Service
@RequiredArgsConstructor
public class MechanicArchiveService {

    private final MechanicRepository mechanicRepository;
    private final ProductRepository productRepository;
    private final ArchiveSupport support;
    private final AuditRecorder auditRecorder;

    @Transactional(readOnly = true)
    public PagedResponse<ArchivedMechanicItemResponse> listArchivedMechanics(
            String stage,
            int page,
            int size,
            String search
    ) {
        String normalizedStage = support.normalizeStage(stage);
        int safePage = ArchiveSupport.safePage(page);
        int safeSize = ArchiveSupport.safeSize(size);
        String query = ArchiveSupport.query(search);
        int retentionDays = support.readRetentionDays();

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
        int fromIndex = Math.min((safePage - 1) * safeSize, combined.size());
        int toIndex = Math.min(fromIndex + safeSize, combined.size());

        return ArchiveSupport.paged(combined.subList(fromIndex, toIndex), totalItems, safePage, safeSize);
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

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_SERVICE",
                "service",
                serviceId,
                "Restored service to active catalog: " + service.getProductName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_SERVICE",
                "service",
                serviceId,
                "Moved service to Deleted Folder: " + service.getProductName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_SERVICE",
                "service",
                serviceId,
                "Moved service from Deleted Folder to Archive: " + service.getProductName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_SERVICE",
                "service",
                serviceId,
                "Permanently deleted service: " + service.getProductName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "RESTORE_MECHANIC",
                "mechanic",
                mechanicId,
                "Restored mechanic to active: " + mechanic.getFullName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "TRASH_MECHANIC",
                "mechanic",
                mechanicId,
                "Moved mechanic to Deleted Folder: " + mechanic.getFullName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "ARCHIVE_MECHANIC",
                "mechanic",
                mechanicId,
                "Moved mechanic from Deleted Folder to Archive: " + mechanic.getFullName()
        );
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

        auditRecorder.recordByActor(
                actorUsername,
                "PERMANENT_DELETE_MECHANIC",
                "mechanic",
                mechanicId,
                "Permanently deleted mechanic: " + mechanic.getFullName()
        );
    }

    private ArchivedMechanicItemResponse toArchivedMechanicResponse(
            Mechanic m,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = m.getDeletedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedMechanicItemResponse.builder()
                .mechanicId(m.getMechanicId())
                .mechanicCode(String.format("MECH-%04d", m.getMechanicId()))
                .fullName(m.getFullName())
                .itemType("Mechanic")
                .defaultFee(null)
                .earningsAdjustment(m.getEarningsAdjustment())
                .status(m.getStatus())
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }

    private ArchivedMechanicItemResponse toArchivedServiceCatalogResponse(
            Product s,
            String stage,
            int retentionDays,
            OffsetDateTime now
    ) {
        OffsetDateTime effectiveDeletedAt = s.getDeletedAt() != null ? s.getDeletedAt() : s.getCreatedAt();
        ArchiveSupport.RetentionInfo retention =
                ArchiveSupport.retention(stage, effectiveDeletedAt, retentionDays, now);

        return ArchivedMechanicItemResponse.builder()
                .mechanicId(s.getProductId())
                .mechanicCode(s.getSku())
                .fullName(s.getProductName())
                .itemType("Service")
                .defaultFee(s.getPosPrice())
                .earningsAdjustment(null)
                .status("Deleted".equals(stage) ? "Deleted" : "Archived")
                .deletedAt("Deleted".equals(stage) ? effectiveDeletedAt : null)
                .daysRemaining(retention.daysRemaining())
                .scheduledDeleteDate(retention.scheduledDeleteDate())
                .build();
    }
}

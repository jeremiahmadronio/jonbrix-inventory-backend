package com.jonbrix.inventory.analytics.service;

import com.jonbrix.inventory.analytics.dto.ReportsOverviewResponse;
import com.jonbrix.inventory.catalog.model.Supplier;
import com.jonbrix.inventory.catalog.repository.SupplierRepository;
import com.jonbrix.inventory.purchasing.model.PurchaseOrder;
import com.jonbrix.inventory.purchasing.model.PurchaseOrderItem;
import com.jonbrix.inventory.purchasing.repository.PurchaseOrderRepository;
import com.jonbrix.inventory.returns.model.CustomerReturn;
import com.jonbrix.inventory.returns.model.CustomerReturnItem;
import com.jonbrix.inventory.returns.model.SupplierReturn;
import com.jonbrix.inventory.returns.model.SupplierReturnItem;
import com.jonbrix.inventory.returns.repository.CustomerReturnRepository;
import com.jonbrix.inventory.returns.repository.SupplierReturnRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the supplier side of the reports overview: per-supplier order/return
 * aggregates and the combined purchase-order / supplier-return / customer-return
 * table, all filtered by the report date range.
 */
@Component
@RequiredArgsConstructor
class SupplierReportAssembler {

    private final SupplierRepository supplierRepository;
    private final PurchaseOrderRepository purchaseOrderRepository;
    private final SupplierReturnRepository supplierReturnRepository;
    private final CustomerReturnRepository customerReturnRepository;

    /** The supplier-derived figures consumed by the reports overview. */
    record Section(
            List<ReportsOverviewResponse.SupplierRow> supplierRows,
            List<ReportsOverviewResponse.OrderReturnRow> orderReturnRows
    ) {
    }

    Section assemble(LocalDate fromDate, LocalDate toDate) {
        // Active Suppliers + Purchase Orders + Supplier Returns + Customer Returns
        // (strictly excluding deleted/purged/archived)
        List<Supplier> activeSuppliers = supplierRepository.findAllActive();
        Map<Long, SupplierAggregate> supplierAggMap = new LinkedHashMap<>();
        for (Supplier sup : activeSuppliers) {
            supplierAggMap.put(sup.getSupplierId(), new SupplierAggregate(sup.getSupplierName()));
        }

        List<PurchaseOrder> activeOrders = purchaseOrderRepository.findAll().stream()
                .filter(o -> o.getDeletedAt() == null
                        && o.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(o.getStatus())
                        && !"Archived".equalsIgnoreCase(o.getStatus()))
                .filter(o -> ReportSupport.isWithinDateRange(ReportSupport.toLocalDate(o.getCreatedAt()), fromDate, toDate))
                .toList();

        List<SupplierReturn> activeSupplierReturns = supplierReturnRepository.findAll().stream()
                .filter(r -> r.getDeletedAt() == null
                        && r.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(r.getStatus())
                        && !"Archived".equalsIgnoreCase(r.getStatus()))
                .filter(r -> ReportSupport.isWithinDateRange(ReportSupport.toLocalDate(r.getCreatedAt()), fromDate, toDate))
                .toList();

        List<CustomerReturn> activeCustomerReturns = customerReturnRepository.findAll().stream()
                .filter(r -> r.getDeletedAt() == null
                        && r.getPurgedAt() == null
                        && !"Deleted".equalsIgnoreCase(r.getStatus())
                        && !"Archived".equalsIgnoreCase(r.getStatus()))
                .filter(r -> ReportSupport.isWithinDateRange(r.getReturnDate(), fromDate, toDate))
                .toList();

        List<OrderReturnEntry> orderReturnEntries = new ArrayList<>();

        for (PurchaseOrder o : activeOrders) {
            int qty = 0;
            if (o.getItems() != null) {
                for (PurchaseOrderItem item : o.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String supplierName = o.getSupplier() != null ? o.getSupplier().getSupplierName() : "—";
            if (o.getSupplier() != null && supplierAggMap.containsKey(o.getSupplier().getSupplierId())) {
                SupplierAggregate sa = supplierAggMap.get(o.getSupplier().getSupplierId());
                sa.orders++;
                if ("Received".equalsIgnoreCase(o.getStatus())) {
                    sa.received++;
                    sa.units += qty;
                }
            }
            orderReturnEntries.add(new OrderReturnEntry(
                    o.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(o.getOrderCode())
                            .type("Purchase Order")
                            .party(supplierName)
                            .date(ReportSupport.formatDate(ReportSupport.toLocalDate(o.getCreatedAt())))
                            .qty(qty)
                            .status(o.getStatus())
                            .build()
            ));
        }

        for (SupplierReturn sr : activeSupplierReturns) {
            int qty = 0;
            if (sr.getItems() != null) {
                for (SupplierReturnItem item : sr.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String supplierName = sr.getSupplier() != null ? sr.getSupplier().getSupplierName() : "—";
            if (sr.getSupplier() != null && supplierAggMap.containsKey(sr.getSupplier().getSupplierId())) {
                supplierAggMap.get(sr.getSupplier().getSupplierId()).returns++;
            }
            orderReturnEntries.add(new OrderReturnEntry(
                    sr.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(String.format("SR-%06d", sr.getReturnId()))
                            .type("Supplier Return")
                            .party(supplierName)
                            .date(ReportSupport.formatDate(ReportSupport.toLocalDate(sr.getCreatedAt())))
                            .qty(qty)
                            .status(sr.getStatus())
                            .build()
            ));
        }

        for (CustomerReturn cr : activeCustomerReturns) {
            int qty = 0;
            if (cr.getItems() != null) {
                for (CustomerReturnItem item : cr.getItems()) {
                    qty += item.getQuantity() != null ? item.getQuantity() : 0;
                }
            }
            String invoiceRef = cr.getSale() != null
                    ? String.format("INV-%06d (%s)", cr.getSale().getInvoiceId(), cr.getReturnType())
                    : cr.getReturnType();
            orderReturnEntries.add(new OrderReturnEntry(
                    cr.getCreatedAt(),
                    ReportsOverviewResponse.OrderReturnRow.builder()
                            .code(cr.getRmaNumber())
                            .type("Customer Return")
                            .party(invoiceRef)
                            .date(ReportSupport.formatDate(cr.getReturnDate()))
                            .qty(qty)
                            .status(cr.getStatus())
                            .build()
            ));
        }

        orderReturnEntries.sort(Comparator.comparing(
                (OrderReturnEntry e) -> e.sortTime,
                Comparator.nullsLast(Comparator.reverseOrder())
        ));
        List<ReportsOverviewResponse.OrderReturnRow> orderReturnRows = orderReturnEntries.stream()
                .map(e -> e.row)
                .toList();

        List<ReportsOverviewResponse.SupplierRow> supplierRows = supplierAggMap.values().stream()
                .sorted(Comparator.comparingLong((SupplierAggregate s) -> s.units).reversed()
                        .thenComparing(s -> s.supplierName, String.CASE_INSENSITIVE_ORDER))
                .map(s -> ReportsOverviewResponse.SupplierRow.builder()
                        .supplier(s.supplierName)
                        .orders(s.orders)
                        .received(s.received)
                        .units(s.units)
                        .returns(s.returns)
                        .fulfillmentPct(ReportSupport.percentOf(s.received, s.orders))
                        .build())
                .toList();

        return new Section(supplierRows, orderReturnRows);
    }

    private static final class SupplierAggregate {
        final String supplierName;
        long orders = 0;
        long received = 0;
        long units = 0;
        long returns = 0;

        SupplierAggregate(String supplierName) {
            this.supplierName = supplierName;
        }
    }

    private static final class OrderReturnEntry {
        final OffsetDateTime sortTime;
        final ReportsOverviewResponse.OrderReturnRow row;

        OrderReturnEntry(OffsetDateTime sortTime, ReportsOverviewResponse.OrderReturnRow row) {
            this.sortTime = sortTime;
            this.row = row;
        }
    }
}

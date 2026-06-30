package com.jonbrix.inventory.auth.model;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class PermissionCatalog {

    public record ActionDef(String id, String name) {}

    public record ModuleDef(String id, String name, List<ActionDef> actions) {}

    public static final List<ModuleDef> MODULES = List.of(
            new ModuleDef("dashboard", "Dashboard", List.of(
                    new ActionDef("sales-summary", "View sales summary"),
                    new ActionDef("sales-chart", "View sales chart"),
                    new ActionDef("stock-alerts", "View stock alerts"),
                    new ActionDef("recent-activity", "View recent activity")
            )),
            new ModuleDef("pos", "POS Terminal", List.of(
                    new ActionDef("process-sale", "Process sale"),
                    new ActionDef("apply-discount", "Apply discount"),
                    new ActionDef("manage-shift", "Open and close shift")
            )),
            new ModuleDef("sales", "Sales", List.of(
                    new ActionDef("view-transactions", "View transactions"),
                    new ActionDef("void-refund", "Void or refund sale"),
                    new ActionDef("cashier-logs", "View cashier logs")
            )),
            new ModuleDef("services", "Services", List.of(
                    new ActionDef("view-services", "View services"),
                    new ActionDef("manage-mechanics", "Create and edit mechanics"),
                    new ActionDef("manage-service-catalog", "Manage service catalog"),
                    new ActionDef("manage-commission", "Manage commission settings")
            )),
            new ModuleDef("inventory", "Inventory", List.of(
                    new ActionDef("view-stock", "View stock"),
                    new ActionDef("adjust-stock", "Adjust stock"),
                    new ActionDef("archive-inventory", "Archive item"),
                    new ActionDef("trash-inventory", "Move item to trash")
            )),
            new ModuleDef("products", "Products (Master)", List.of(
                    new ActionDef("view-products", "View products"),
                    new ActionDef("create-product", "Create product"),
                    new ActionDef("edit-product", "Edit product"),
                    new ActionDef("import-products", "Import products"),
                    new ActionDef("archive-product", "Archive product"),
                    new ActionDef("trash-product", "Delete product")
            )),
            new ModuleDef("suppliers", "Suppliers", List.of(
                    new ActionDef("view-suppliers", "View suppliers"),
                    new ActionDef("create-supplier", "Create supplier"),
                    new ActionDef("edit-supplier", "Edit supplier"),
                    new ActionDef("archive-supplier", "Archive supplier"),
                    new ActionDef("trash-supplier", "Delete supplier")
            )),
            new ModuleDef("orders", "Orders & Returns", List.of(
                    new ActionDef("view-orders", "View orders and returns"),
                    new ActionDef("create-order", "Create purchase order"),
                    new ActionDef("receive-order", "Receive order"),
                    new ActionDef("create-return", "Create return"),
                    new ActionDef("archive-order", "Archive order"),
                    new ActionDef("trash-order", "Delete order")
            )),
            new ModuleDef("forecasting", "Forecasting", List.of(
                    new ActionDef("view-forecasting", "View forecasting"),
                    new ActionDef("view-stock-prediction", "View stock prediction")
            )),
            new ModuleDef("reports", "Reports", List.of(
                    new ActionDef("view-reports", "View reports"),
                    new ActionDef("export-reports", "Export reports")
            )),
            new ModuleDef("archive", "Archive", List.of(
                    new ActionDef("view-archive", "View archived items"),
                    new ActionDef("restore-archive", "Restore item"),
                    new ActionDef("move-to-trash", "Move to deleted folder"),
                    new ActionDef("permanent-delete", "Permanently delete item")
            )),
            new ModuleDef("users", "Users & Roles", List.of(
                    new ActionDef("view-users", "View users and roles"),
                    new ActionDef("create-user", "Create user"),
                    new ActionDef("edit-user", "Edit user"),
                    new ActionDef("archive-user", "Archive user"),
                    new ActionDef("delete-user", "Delete user"),
                    new ActionDef("manage-permissions", "Manage role permissions")
            )),
            new ModuleDef("audit-log", "Audit Log", List.of(
                    new ActionDef("view-audit-log", "View activity log"),
                    new ActionDef("filter-audit-log", "Filter activity log"),
                    new ActionDef("export-audit-log", "Export activity log"),
                    new ActionDef("view-critical-actions", "View critical actions")
            ))
    );

    private static final Set<String> CANONICAL_KEYS = MODULES.stream()
            .flatMap(m -> m.actions().stream().map(a -> key(m.id(), a.id())))
            .collect(Collectors.toUnmodifiableSet());

    private PermissionCatalog() {}

    public static String key(String moduleId, String actionId) {
        return moduleId + "::" + actionId;
    }

    public static boolean isCanonical(String moduleId, String actionId) {
        return moduleId != null && actionId != null && CANONICAL_KEYS.contains(key(moduleId, actionId));
    }

    public static Map<String, List<String>> buildFullPermissionsMap() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (ModuleDef module : MODULES) {
            map.put(
                    module.id(),
                    module.actions().stream().map(ActionDef::id).toList()
            );
        }
        return map;
    }
}

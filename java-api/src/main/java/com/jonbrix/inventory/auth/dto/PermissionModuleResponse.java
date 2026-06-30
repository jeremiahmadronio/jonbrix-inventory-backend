package com.jonbrix.inventory.auth.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PermissionModuleResponse {

    private String id;
    private String name;
    private List<PermissionActionItem> actions;

    @Getter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class PermissionActionItem {
        private String id;
        private String name;
    }
}

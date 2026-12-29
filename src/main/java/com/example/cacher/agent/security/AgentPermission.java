package com.example.cacher.agent.security;

import java.util.Arrays;
import java.util.Optional;

/** Stable resource-name/scope contract shared with Keycloak Authorization Services. */
public enum AgentPermission {
    CACHE_READ("cache-records", "read", "PERM_CACHE_READ"),
    CACHE_UPDATE("cache-records", "update", "PERM_CACHE_UPDATE"),
    CACHE_APPROVE("cache-records", "approve", "PERM_CACHE_APPROVE"),
    CACHE_REJECT("cache-records", "reject", "PERM_CACHE_REJECT");

    private final String resourceName;
    private final String scope;
    private final String authority;

    AgentPermission(String resourceName, String scope, String authority) {
        this.resourceName = resourceName;
        this.scope = scope;
        this.authority = authority;
    }

    public String resourceName() { return resourceName; }
    public String scope() { return scope; }
    public String authority() { return authority; }

    public static Optional<AgentPermission> find(String resourceName, String scope) {
        return Arrays.stream(values())
                .filter(permission -> permission.resourceName.equals(resourceName)
                        && permission.scope.equals(scope))
                .findFirst();
    }
}

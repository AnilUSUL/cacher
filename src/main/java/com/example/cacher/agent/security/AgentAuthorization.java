package com.example.cacher.agent.security;

import com.example.cacher.agent.conversation.ConversationOwner;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** All registered services share the same RPT permissions. Roles never grant access here. */
@Component
public class AgentAuthorization {
    public boolean canRead() { return has(AgentPermission.CACHE_READ); }
    public boolean canUpdate() { return canRead() && has(AgentPermission.CACHE_UPDATE); }
    public boolean canApprove() { return canUpdate() && has(AgentPermission.CACHE_APPROVE); }
    public boolean canReject() { return canUpdate() && has(AgentPermission.CACHE_REJECT); }
    public boolean canReview() { return canApprove() || canReject(); }
    public void requireRead() { if (!canRead()) throw denied(); }
    public void requireUpdate() { if (!canUpdate()) throw denied(); }
    public void requireApprove() { if (!canApprove()) throw denied(); }
    public void requireReject() { if (!canReject()) throw denied(); }
    public void requireReview() { if (!canReview()) throw denied(); }

    public record Actions(boolean read, boolean update, boolean approve, boolean reject) {}
    public record Pages(boolean cacheOperations, boolean aiChat, boolean approvals) {}
    public record Permissions(Actions operations, Pages pages) {}
    public Permissions permissions() {
        return new Permissions(new Actions(canRead(),canUpdate(),canApprove(),canReject()),
                new Pages(canRead(),canRead(),canUpdate()));
    }
    public String operationsScope() {
        return "v3:client-cache:read:"+canRead()+";update:"+canUpdate()+";approve:"+canApprove()+";reject:"+canReject();
    }
    public String displayName() {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken token) {
            var jwt=token.getToken();
            String username=jwt.getClaimAsString("preferred_username");
            if (validName(username)) return username.trim();
        }
        return null;
    }
    private boolean validName(String value) { return value!=null && !value.isBlank() && value.trim().length()<=255; }
    public ConversationOwner owner() {
        return ConversationOwner.from(SecurityContextHolder.getContext().getAuthentication());
    }
    public ConversationOwner requireActor(String actor) {
        var owner=owner();
        if (!owner.subject().equals(actor)) throw denied();
        return owner;
    }
    private boolean has(AgentPermission permission) {
        var authentication=SecurityContextHolder.getContext().getAuthentication();
        return authentication!=null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)
                && authentication.getAuthorities().stream().anyMatch(a -> permission.authority().equals(a.getAuthority()));
    }
    private AccessDeniedException denied() { return new AccessDeniedException("Bu işlem için yetkiniz yok."); }
}

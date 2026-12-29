package com.example.cacher.agent.security;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Maps RPT permissions after JWT signature, issuer, audience and time validation.
 * Authentication is performed by the resource server before this converter runs.
 */
public final class RptAuthoritiesConverter implements Converter<Jwt, Collection<GrantedAuthority>> {
    @Override
    public Collection<GrantedAuthority> convert(Jwt jwt) {
        Object authorization = jwt.getClaims().get("authorization");
        if (!(authorization instanceof Map<?, ?> claims)
                || !(claims.get("permissions") instanceof List<?> permissions)) {
            return List.of();
        }

        var authorities = new LinkedHashSet<GrantedAuthority>();
        for (Object entry : permissions) {
            if (!(entry instanceof Map<?, ?> permission)
                    || !(permission.get("rsname") instanceof String resourceName)
                    || !(permission.get("scopes") instanceof List<?> scopes)) {
                continue;
            }
            for (Object value : scopes) {
                if (value instanceof String scope) {
                    AgentPermission.find(resourceName, scope)
                            .ifPresent(known -> authorities.add(new SimpleGrantedAuthority(known.authority())));
                }
            }
        }
        return List.copyOf(authorities);
    }
}

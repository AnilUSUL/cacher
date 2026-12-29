package com.example.cacher.agent;

import com.example.cacher.agent.conversation.ConversationOwner;
import jakarta.persistence.criteria.*;
import java.time.Instant;
import java.util.*;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/** Filtering, ownership and ordering are applied before database pagination and counting. */
public final class CacheChangeSearch {
    public enum SortField { id, actorName, serviceName, operationType, requestedAt, reason, status }
    private CacheChangeSearch() {}

    static Specification<CacheChange> match(ConversationOwner owner, boolean review, ChangeStatus status,
            Instant now, String requestId, String actorName, String serviceName, SortField sortBy, Sort.Direction direction, Instant from, Instant to, OperationType operationType) {
        return (root,query,cb) -> {
            // Keep exact identity semantics, including trailing spaces, on SQL Server BIN2 columns.
            var own=cb.and(cb.equal(cb.concat(root.get("actor"),"#"),owner.subject()+"#"),
                    cb.equal(cb.concat(root.get("actorIssuer"),"#"),owner.issuer()+"#"));
            var predicates=new ArrayList<Predicate>();
            predicates.add(review ? cb.and(cb.isNotNull(root.get("submittedAt")),cb.not(own)) : own);
            var effectiveStatus=cb.<ChangeStatus>selectCase().when(cb.and(
                    root.get("status").in(ChangeStatus.DRAFT,ChangeStatus.PENDING_APPROVAL),
                    cb.lessThanOrEqualTo(root.get("expiresAt"),now)),ChangeStatus.EXPIRED).otherwise(root.get("status"));
            if (operationType!=null) predicates.add(cb.equal(root.get("operationType"),operationType));
            if (status!=null) predicates.add(cb.equal(effectiveStatus,status));
            var requestedAt=cb.<Instant>coalesce(root.get("submittedAt"),root.get("createdAt"));
            if (from!=null) predicates.add(cb.greaterThanOrEqualTo(requestedAt,from));
            if (to!=null) predicates.add(cb.lessThan(requestedAt,to));
            if (present(requestId)) predicates.add(contains(cb,root.get("id"),requestId));
            var displayedActor=cb.<String>coalesce(root.get("actorName"),root.get("actor"));
            var displayedService=cb.<String>coalesce(root.get("serviceName"),root.get("serviceCode"));
            if (present(actorName)) predicates.add(cb.or(contains(cb,displayedActor,actorName),contains(cb,root.get("actor"),actorName)));
            if (present(serviceName)) predicates.add(cb.or(contains(cb,displayedService,serviceName),contains(cb,root.get("serviceCode"),serviceName)));
            if (query.getResultType()!=Long.class && query.getResultType()!=long.class) {
                Expression<?> order=switch(sortBy) {
                    case actorName -> displayedActor;
                    case serviceName -> displayedService;
                    case operationType -> {
                        var display=cb.<String>selectCase();
                        for(var type:OperationType.values()) display.when(cb.equal(root.get("operationType"),type),type.label());
                        yield display.otherwise("—");
                    }
                    case requestedAt -> requestedAt;
                    case status -> effectiveStatus;
                    case id -> root.get("id");
                    case reason -> root.get("reason");
                };
                boolean asc=direction==Sort.Direction.ASC;
                var orders=new ArrayList<Order>();
                orders.add(asc ? cb.asc(order) : cb.desc(order));
                if (sortBy!=SortField.id) orders.add(asc ? cb.asc(root.get("id")) : cb.desc(root.get("id")));
                query.orderBy(orders);
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
    private static boolean present(String value) { return value!=null && !value.isBlank(); }
    private static Predicate contains(CriteriaBuilder cb, Expression<String> field, String value) {
        String escaped=value.trim().toLowerCase(Locale.ROOT).replace("ı","i").replace("i\u0307","i").replace("!","!!").replace("%","!%")
                .replace("_","!_").replace("[","![");
        // Normalize dotted/dotless I in display searches across Turkish and English DB locales.
        var folded=cb.function("replace",String.class,cb.lower(field),cb.literal("ı"),cb.literal("i"));
        var normalized=cb.function("replace",String.class,folded,cb.literal("i\u0307"),cb.literal("i"));
        return cb.like(normalized,"%"+escaped+"%",'!');
    }
}

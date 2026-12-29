package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.ResponsePatternDtos.*;
import com.example.cacher.dto.ServiceUsageDtos.Option;
import com.example.cacher.entity.*;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ResponsePatternAdminService {
    private final ResponseKeyPatternRepository patterns;
    private final CacheDefinitionRepository definitions;
    private final ResponseItemPathValueRepository values;
    @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
    private final ServiceUsageRepository usages;
    private final ExternalServiceRepository services;
    private final AgentAuthorization authorization;
    public ResponsePatternAdminService(ResponseKeyPatternRepository patterns, CacheDefinitionRepository definitions,
            ServiceUsageRepository usages, ExternalServiceRepository services, ResponseItemPathValueRepository values, AgentAuthorization authorization) {
        this.values=values; this.patterns=patterns; this.definitions=definitions; this.usages=usages; this.services=services; this.authorization=authorization;
    }
    @Transactional(readOnly=true)
    public Listing list(Long clientId, Long serviceId, int page) {
        authorization.requireRead();
        if(page<0) throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","Sayfa numarası negatif olamaz.");
        var result=patterns.search(clientId,serviceId,PageRequest.of(page,25,Sort.by("id").descending()));
        var byPattern=values.findByResponseKeyPatternIdInOrderByIdAsc(result.stream().map(ResponseKeyPattern::getId).toList()).stream()
                .collect(java.util.stream.Collectors.groupingBy(v->v.getResponseKeyPattern().getId()));
        return new Listing(result.stream().map(p->row(p,byPattern.getOrDefault(p.getId(),List.of()).stream().map(ResponseItemPathValue::getItemPathValue).toList())).toList(),result.getTotalElements(),result.getTotalPages(),page);
    }
    @Transactional
    public Row create(Input input) {
        authorization.requireUpdate(); validateInput(input);
        long target=targetUsage(input);
        var usage=lockUsages(target,target).get(target);
        checkPair(usage,input);
        var pattern=patterns.saveAndFlush(new ResponseKeyPattern(definition(usage),input.itemPath(),1,1));
        replaceValues(pattern,input.itemPathValues());
        return row(pattern,input.itemPathValues());
    }
    @Transactional
    public Row update(long id, Input input) {
        authorization.requireUpdate(); validateInput(input);
        long original=patterns.findUsageId(id).orElseThrow(this::notFound), target=targetUsage(input);
        var locked=lockUsages(original,target);
        checkPair(locked.get(target),input);
        var pattern=lockPattern(id,original,input.version());
        // Value-only edits must invalidate the parent version too.
        entityManager.lock(pattern,jakarta.persistence.LockModeType.PESSIMISTIC_FORCE_INCREMENT);
        pattern.configure(original==target ? pattern.getCacheDefinition() : definition(locked.get(target)),input.itemPath());
        replaceValues(pattern,input.itemPathValues());
        patterns.flush();
        return row(pattern,input.itemPathValues());
    }
    @Transactional
    public void delete(long id, long version) {
        authorization.requireUpdate();
        long original=patterns.findUsageId(id).orElseThrow(this::notFound);
        lockUsages(original,original);
        var pattern=lockPattern(id,original,version);
        values.deleteAll(values.findByResponseKeyPatternIdOrderByIdAsc(id)); values.flush();
        patterns.delete(pattern); patterns.flush();
    }
    private long targetUsage(Input input) {
        var ids=usages.findPairIds(input.clientId(),input.externalServiceId());
        if(ids.isEmpty()) throw error(HttpStatus.BAD_REQUEST,"USAGE_REQUIRED","Seçilen Client ve External Service için önce Bayatlama oluşturun.");
        if(ids.size()>1) throw error(HttpStatus.CONFLICT,"USAGE_AMBIGUOUS","Bu Client ve External Service için birden fazla Bayatlama var. Önce bu tanımları düzenleyin.");
        return ids.getFirst();
    }
    // Same external-service -> usage lock order as proxy calls and definition administration.
    private Map<Long,ServiceUsage> lockUsages(long original,long target) {
        var ids=new TreeSet<Long>(List.of(original,target));
        var serviceIds=new TreeSet<Long>(); var expected=new HashMap<Long,Long>();
        for(long id:ids) { long serviceId=usages.findExternalServiceId(id).orElseThrow(this::notFound); expected.put(id,serviceId); serviceIds.add(serviceId); }
        for(long id:serviceIds) services.findLockedById(id).orElseThrow(this::notFound);
        var locked=new HashMap<Long,ServiceUsage>();
        for(long id:ids) {
            var usage=usages.findLockedById(id).orElseThrow(this::notFound);
            if(!usage.getExternalService().getId().equals(expected.get(id))) throw stale();
            locked.put(id,usage);
        }
        return locked;
    }
    private void checkPair(ServiceUsage usage,Input input) {
        if(!usage.getClientSystem().getId().equals(input.clientId()) || !usage.getExternalService().getId().equals(input.externalServiceId())) throw stale();
    }
    private ResponseKeyPattern lockPattern(long id,long usageId,Long version) {
        if(version==null) throw error(HttpStatus.BAD_REQUEST,"VERSION_REQUIRED","Kayıt sürümü gerekli.");
        var pattern=patterns.findLockedById(id).orElseThrow(this::notFound);
        if(pattern.getVersion()!=version || pattern.getCacheDefinition().getServiceUsage().getId()!=usageId) throw stale();
        return pattern;
    }
    private CacheDefinition definition(ServiceUsage usage) {
        var existing=definitions.findByServiceUsageIdOrderByIdAsc(usage.getId());
        return existing.isEmpty() ? definitions.saveAndFlush(new CacheDefinition(usage,"Cache kuralları",null,1)) : existing.getFirst();
    }
    private void validateInput(Input input) {
        try {
            var expression=PatternExpression.compile(input.itemPath(),1);
            if(input.itemPathValues()==null) throw PatternExpression.configuration("Değer listesi gerekli.");
            for(String value:input.itemPathValues()) expression.expectedValues(value);
        } catch(ProxyException ex) { throw error(HttpStatus.BAD_REQUEST,"INVALID_RESPONSE_PATTERN",ex.getMessage()); }
    }
    private void replaceValues(ResponseKeyPattern pattern,List<String> content) {
        values.deleteAll(values.findByResponseKeyPatternIdOrderByIdAsc(pattern.getId()));
        values.flush();
        values.saveAllAndFlush(content.stream().map(value->new ResponseItemPathValue(pattern,value)).toList());
    }
    private Row row(ResponseKeyPattern pattern,List<String> content) {
        var usage=pattern.getCacheDefinition().getServiceUsage();
        return new Row(pattern.getId(),pattern.getVersion(),new Option(usage.getClientSystem().getId(),usage.getClientSystem().getCode(),usage.getClientSystem().getName()),
                new Option(usage.getExternalService().getId(),usage.getExternalService().getCode(),usage.getExternalService().getName()),pattern.getItemPath(),content);
    }
    private ProxyException stale() {return error(HttpStatus.CONFLICT,"RESPONSE_PATTERN_CHANGED","Kayıt veya ilişkili tanım başka bir işlemde değişti. Listeyi yenileyip tekrar deneyin.");}
    private ProxyException notFound() {return error(HttpStatus.NOT_FOUND,"RESPONSE_PATTERN_NOT_FOUND","Response kuralı veya ilişkili tanım bulunamadı.");}
    private ProxyException error(HttpStatus status,String code,String detail) {return new ProxyException(status,code,detail);}
}

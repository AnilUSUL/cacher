package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.RequestPatternDtos.*;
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
public class RequestPatternAdminService {
    private final RequestKeyPatternRepository patterns;
    private final CacheDefinitionRepository definitions;
    private final ServiceUsageRepository usages;
    private final ExternalServiceRepository services;
    private final AgentAuthorization authorization;
    public RequestPatternAdminService(RequestKeyPatternRepository patterns, CacheDefinitionRepository definitions,
            ServiceUsageRepository usages, ExternalServiceRepository services, AgentAuthorization authorization) {
        this.patterns=patterns; this.definitions=definitions; this.usages=usages; this.services=services; this.authorization=authorization;
    }
    @Transactional(readOnly=true)
    public Listing list(Long clientId, Long serviceId, int page) {
        authorization.requireRead();
        if(page<0) throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","Sayfa numarası negatif olamaz.");
        var result=patterns.search(clientId,serviceId,PageRequest.of(page,25,Sort.by("id").descending()));
        return new Listing(result.stream().map(this::row).toList(),result.getTotalElements(),result.getTotalPages(),page);
    }
    @Transactional
    public Row create(Input input) {
        authorization.requireUpdate(); validatePath(input.itemPath());
        long target=targetUsage(input);
        var usage=lockUsages(target,target).get(target);
        checkPair(usage,input);
        return row(patterns.saveAndFlush(new RequestKeyPattern(definition(usage),input.itemPath(),1,null,null,null)));
    }
    @Transactional
    public Row update(long id, Input input) {
        authorization.requireUpdate(); validatePath(input.itemPath());
        long original=patterns.findUsageId(id).orElseThrow(this::notFound), target=targetUsage(input);
        var locked=lockUsages(original,target);
        checkPair(locked.get(target),input);
        var pattern=lockPattern(id,original,input.version());
        pattern.configure(original==target ? pattern.getCacheDefinition() : definition(locked.get(target)),input.itemPath());
        return row(patterns.saveAndFlush(pattern));
    }
    @Transactional
    public void delete(long id, long version) {
        authorization.requireUpdate();
        long original=patterns.findUsageId(id).orElseThrow(this::notFound);
        lockUsages(original,original);
        var pattern=lockPattern(id,original,version);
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
    private RequestKeyPattern lockPattern(long id,long usageId,Long version) {
        if(version==null) throw error(HttpStatus.BAD_REQUEST,"VERSION_REQUIRED","Kayıt sürümü gerekli.");
        var pattern=patterns.findLockedById(id).orElseThrow(this::notFound);
        if(pattern.getVersion()!=version || pattern.getCacheDefinition().getServiceUsage().getId()!=usageId) throw stale();
        return pattern;
    }
    private CacheDefinition definition(ServiceUsage usage) {
        var existing=definitions.findByServiceUsageIdOrderByIdAsc(usage.getId());
        return existing.isEmpty() ? definitions.saveAndFlush(new CacheDefinition(usage,"Cache kuralları",null,1)) : existing.getFirst();
    }
    private void validatePath(String path) {
        try { PatternExpression.compile(path,1); }
        catch(ProxyException ex) { throw error(HttpStatus.BAD_REQUEST,"INVALID_ITEM_PATH",ex.getMessage()); }
    }
    private Row row(RequestKeyPattern pattern) {
        var usage=pattern.getCacheDefinition().getServiceUsage();
        return new Row(pattern.getId(),pattern.getVersion(),new Option(usage.getClientSystem().getId(),usage.getClientSystem().getCode(),usage.getClientSystem().getName()),
                new Option(usage.getExternalService().getId(),usage.getExternalService().getCode(),usage.getExternalService().getName()),pattern.getItemPath());
    }
    private ProxyException stale() {return error(HttpStatus.CONFLICT,"REQUEST_PATTERN_CHANGED","Kayıt veya ilişkili tanım başka bir işlemde değişti. Listeyi yenileyip tekrar deneyin.");}
    private ProxyException notFound() {return error(HttpStatus.NOT_FOUND,"REQUEST_PATTERN_NOT_FOUND","Request kuralı veya ilişkili tanım bulunamadı.");}
    private ProxyException error(HttpStatus status,String code,String detail) {return new ProxyException(status,code,detail);}
}

package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.ServiceUsageDtos.*;
import com.example.cacher.entity.ServiceUsage;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

@Service
public class ServiceUsageAdminService {
    private final ServiceUsageRepository usages;
    private final ClientSystemRepository clients;
    private final ExternalServiceRepository services;
    private final ResponseCacheRepository caches;
    private final CacheDefinitionRepository definitions;
    private final AgentAuthorization authorization;
    public ServiceUsageAdminService(ServiceUsageRepository usages, ClientSystemRepository clients,
            ExternalServiceRepository services, ResponseCacheRepository caches,
            CacheDefinitionRepository definitions, AgentAuthorization authorization) {
        this.usages=usages; this.clients=clients; this.services=services; this.caches=caches;
        this.definitions=definitions; this.authorization=authorization;
    }
    @Transactional(readOnly=true)
    public Listing list(Long clientId, Long serviceId, int page) {
        authorization.requireRead();
        if (page<0) throw error(HttpStatus.BAD_REQUEST,"INVALID_PAGE","Sayfa numarası negatif olamaz.");
        var result=usages.search(clientId,serviceId,PageRequest.of(page,25,Sort.by("id").descending()));
        return new Listing(result.stream().map(this::row).toList(),result.getTotalElements(),result.getTotalPages(),page);
    }
    @Transactional(readOnly=true)
    public Options options() {
        authorization.requireRead();
        return new Options(clients.findAll(Sort.by("code")).stream().map(c->new Option(c.getId(),c.getCode(),c.getName())).toList(),
                services.findAll(Sort.by("code")).stream().map(s->new Option(s.getId(),s.getCode(),s.getName())).toList());
    }
    @Transactional
    public Row create(Input input) {
        authorization.requireUpdate();
        var service=services.findLockedById(input.externalServiceId()).orElseThrow(this::notFound);
        var client=clients.findById(input.clientId()).orElseThrow(this::notFound);
        checkDuplicate(input,0L);
        return row(usages.saveAndFlush(new ServiceUsage(client,service,input.cacheSeconds(),input.connectTimeout(),input.socketTimeout())));
    }
    @Transactional
    public Row update(long id, Input input) {
        authorization.requireUpdate();
        var usage=lock(id,input.externalServiceId());
        checkVersion(usage,input.version());
        boolean changed=!usage.getClientSystem().getId().equals(input.clientId())
                || !usage.getExternalService().getId().equals(input.externalServiceId());
        if (changed) { checkUnreferenced(id); checkDuplicate(input,id); }
        var client=clients.findById(input.clientId()).orElseThrow(this::notFound);
        var service=services.findById(input.externalServiceId()).orElseThrow(this::notFound);
        usage.configure(client,service,input.cacheSeconds(),input.connectTimeout(),input.socketTimeout());
        return row(usages.saveAndFlush(usage));
    }
    @Transactional
    public void delete(long id, long version) {
        authorization.requireUpdate();
        var usage=requireDeletable(id,version);
        usages.delete(usage); usages.flush();
    }
    @Transactional
    public void validateDeletion(long id, long version) {
        authorization.requireUpdate();
        requireDeletable(id,version);
    }
    private ServiceUsage requireDeletable(long id,long version) {
        var usage=lock(id,null);
        checkVersion(usage,version);
        checkUnreferenced(id);
        return usage;
    }
    private ServiceUsage lock(long id, Long targetService) {
        Long original=usages.findExternalServiceId(id).orElseThrow(this::notFound);
        var ids=new TreeSet<Long>(); ids.add(original); if(targetService!=null) ids.add(targetService);
        for(Long serviceId:ids) services.findLockedById(serviceId).orElseThrow(this::notFound);
        var usage=usages.findLockedById(id).orElseThrow(this::notFound);
        if(!usage.getExternalService().getId().equals(original)) throw stale();
        return usage;
    }
    private void checkDuplicate(Input input,long id) {
        if(usages.existsByClientSystemIdAndExternalServiceIdAndIdNot(input.clientId(),input.externalServiceId(),id))
            throw error(HttpStatus.CONFLICT,"USAGE_EXISTS","Bu Client ve External Service için zaten bir bayatlama tanımı var.");
    }
    private void checkUnreferenced(long id) {
        var references=new ArrayList<String>();
        if(caches.existsByServiceUsageId(id)) references.add("cache verileri (response_cache)");
        if(definitions.existsByServiceUsageId(id)) references.add("cache tanımları (cache_definition)");
        if(!references.isEmpty())
            throw error(HttpStatus.CONFLICT,"USAGE_IN_USE","Bu bayatlama kaydına bağlı "+String.join(" ve ",references)+" bulundu. İlişkili kayıtlar varken kayıt silinemez veya Client/Dış Servis bilgisi değiştirilemez. Süre alanlarını güncelleyebilirsiniz.");
    }
    private void checkVersion(ServiceUsage usage,Long version) {
        if(version==null) throw error(HttpStatus.BAD_REQUEST,"VERSION_REQUIRED","Kayıt sürümü gerekli.");
        if(version!=usage.getVersion()) throw stale();
    }
    private ProxyException stale() {return error(HttpStatus.CONFLICT,"USAGE_CHANGED","Kayıt başka bir işlemde değişti. Listeyi yenileyip tekrar deneyin.");}
    private ProxyException notFound() {return error(HttpStatus.NOT_FOUND,"USAGE_NOT_FOUND","Bayatlama kaydı, Client veya External Service bulunamadı.");}
    private ProxyException error(HttpStatus status,String code,String detail) {return new ProxyException(status,code,detail);}
    private Row row(ServiceUsage u) {
        return new Row(u.getId(),u.getVersion(),new Option(u.getClientSystem().getId(),u.getClientSystem().getCode(),u.getClientSystem().getName()),
                new Option(u.getExternalService().getId(),u.getExternalService().getCode(),u.getExternalService().getName()),
                u.getRetentionIntervalDuration(),u.getConnectTimeout(),u.getSocketTimeout());
    }
}

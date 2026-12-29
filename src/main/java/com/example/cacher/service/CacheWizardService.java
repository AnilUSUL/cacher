package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.*;
import com.example.cacher.dto.CacheWizardDtos.*;
import com.example.cacher.entity.*;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

@Service
public class CacheWizardService {
    private final ClientSystemAdminService clientAdmin;
    private final ExternalServiceAdminService serviceAdmin;
    private final ServiceUsageAdminService usageAdmin;
    private final RequestPatternAdminService requestAdmin;
    private final ResponsePatternAdminService responseAdmin;
    private final ClientSystemRepository clients;
    private final ExternalServiceRepository services;
    private final ServiceUsageRepository usages;
    private final RequestKeyPatternRepository requests;
    private final ResponseKeyPatternRepository responses;
    private final CacheWizardOperationRepository operations;
    private final AgentAuthorization authorization;
    private final Validator validator;
    private final JsonMapper mapper;
    @PersistenceContext private EntityManager entityManager;

    public CacheWizardService(ClientSystemAdminService clientAdmin, ExternalServiceAdminService serviceAdmin,
            ServiceUsageAdminService usageAdmin, RequestPatternAdminService requestAdmin, ResponsePatternAdminService responseAdmin,
            ClientSystemRepository clients, ExternalServiceRepository services, ServiceUsageRepository usages,
            RequestKeyPatternRepository requests, ResponseKeyPatternRepository responses,
            CacheWizardOperationRepository operations, AgentAuthorization authorization, Validator validator, JsonMapper mapper) {
        this.clientAdmin=clientAdmin; this.serviceAdmin=serviceAdmin; this.usageAdmin=usageAdmin;
        this.requestAdmin=requestAdmin; this.responseAdmin=responseAdmin; this.clients=clients; this.services=services;
        this.usages=usages; this.requests=requests; this.responses=responses; this.operations=operations;
        this.authorization=authorization; this.validator=validator; this.mapper=mapper;
    }

    @Transactional
    public Result save(Input input) {
        authorization.requireUpdate();
        if(input==null || !validator.validate(input).isEmpty())
            throw error(HttpStatus.BAD_REQUEST,"INVALID_WIZARD","Her adımda mevcut bir tanım seçin veya yeni tanımın zorunlu alanlarını doldurun.");
        var owner=authorization.owner();
        String id=input.operationId().toString(), hash=fingerprint(input);
        var previous=operations.findById(id);
        if(previous.isPresent()) {
            var receipt=previous.get();
            if(!receipt.belongsTo(owner)) throw notFound();
            if(!hash.equals(receipt.getRequestHash())) throw error(HttpStatus.CONFLICT,"WIZARD_OPERATION_CHANGED","Bu işlem numarası farklı bir tanım için kullanılmış. Yeni bir wizard başlatın.");
            return mapper.readValue(receipt.getResultJson(),Result.class);
        }
        // Persist (not merge) reserves the unique operation ID before any definition write.
        var receipt=new CacheWizardOperation(id,owner,hash);
        entityManager.persist(receipt); entityManager.flush();

        // All nested administration calls join this transaction. Lock all touched graphs in a fixed order.
        var changes=input.changes()==null ? new Changes(null,null,null,null,null) : input.changes();
        lockChanges(input,changes);
        var serviceSelection=applyChanges(input.externalService(),changes.externalServices(), change->{
            var value=change.value(); var ref=change.existing();
            var row=ref==null ? serviceAdmin.create(value) : serviceAdmin.update(ref.id(),new ExternalServiceDtos.Input(value.code(),value.name(),value.url(),ref.version()));
            return new Reference(row.id(),row.version());
        });
        var clientSelection=applyChanges(input.client(),changes.clients(), change->{
            var value=change.value(); var ref=change.existing();
            var row=ref==null ? clientAdmin.create(value) : clientAdmin.update(ref.id(),new ClientSystemDtos.Input(value.code(),value.name(),ref.version()));
            return new Reference(row.id(),row.version());
        });
        long serviceId=resolveService(serviceSelection), clientId=resolveClient(clientSelection);
        // Related mutations may only touch the pair displayed in the wizard, never reparent other records.
        for(var change:changes.usages()) if(change.existing()!=null) checkUsagePair(change.existing().id(),clientId,serviceId);
        for(var change:changes.requestPatterns()) if(change.existing()!=null) checkUsagePair(requests.findUsageId(change.existing().id()).orElseThrow(this::stale),clientId,serviceId);
        for(var change:changes.responsePatterns()) if(change.existing()!=null) checkUsagePair(responses.findUsageId(change.existing().id()).orElseThrow(this::stale),clientId,serviceId);

        var usageSelection=applyChanges(input.usage(),changes.usages(), change->{
            var value=change.value(); var ref=change.existing();
            var data=new ServiceUsageDtos.Input(clientId,serviceId,value.cacheSeconds(),value.connectTimeout(),value.socketTimeout(),ref==null?null:ref.version());
            var row=ref==null ? usageAdmin.create(data) : usageAdmin.update(ref.id(),data);
            return new Reference(row.id(),row.version());
        });
        long usageId=resolveUsage(usageSelection,clientId,serviceId);
        for(var change:changes.requestPatterns()) if(change.existing()!=null && requests.findUsageId(change.existing().id()).orElseThrow(this::stale)!=usageId) throw mismatch();
        for(var change:changes.responsePatterns()) if(change.existing()!=null && responses.findUsageId(change.existing().id()).orElseThrow(this::stale)!=usageId) throw mismatch();
        for(var ref:changes.requestPatternDeletions()) if(requests.findUsageId(ref.id()).orElseThrow(this::stale)!=usageId) throw mismatch();
        for(var ref:changes.responsePatternDeletions()) if(responses.findUsageId(ref.id()).orElseThrow(this::stale)!=usageId) throw mismatch();
        validateDeletions(input.requestPattern(),changes.requestPatterns(),changes.requestPatternDeletions());
        validateDeletions(input.responsePattern(),changes.responsePatterns(),changes.responsePatternDeletions());
        // The service/usage locks also serialize concurrent pattern administration.
        validateSinglePattern("Request",requests.countByCacheDefinitionServiceUsageId(usageId),input.requestPattern(),changes.requestPatterns(),changes.requestPatternDeletions());
        validateSinglePattern("Response",responses.countByCacheDefinitionServiceUsageId(usageId),input.responsePattern(),changes.responsePatterns(),changes.responsePatternDeletions());
        // Deletions and replacements share the outer transaction and its operation receipt.
        for(var ref:changes.requestPatternDeletions()) requestAdmin.delete(ref.id(),ref.version());
        for(var ref:changes.responsePatternDeletions()) responseAdmin.delete(ref.id(),ref.version());
        var requestSelection=applyChanges(input.requestPattern(),changes.requestPatterns(), change->{
            var ref=change.existing();
            var data=new RequestPatternDtos.Input(clientId,serviceId,change.value().itemPath(),ref==null?null:ref.version());
            var row=ref==null ? requestAdmin.create(data) : requestAdmin.update(ref.id(),data);
            return new Reference(row.id(),row.version());
        });
        var responseSelection=applyChanges(input.responsePattern(),changes.responsePatterns(), change->{
            var ref=change.existing(); var value=change.value();
            var data=new ResponsePatternDtos.Input(clientId,serviceId,value.itemPath(),value.itemPathValues(),ref==null?null:ref.version());
            var row=ref==null ? responseAdmin.create(data) : responseAdmin.update(ref.id(),data);
            return new Reference(row.id(),row.version());
        });
        long requestId=resolveRequest(requestSelection,clientId,serviceId,usageId);
        long responseId=resolveResponse(responseSelection,clientId,serviceId,usageId);
        var result=new Result(input.operationId(),clientId,serviceId,usageId,requestId,responseId);
        receipt.complete(mapper.writeValueAsString(result));
        entityManager.flush();
        return result;
    }

    @Transactional(readOnly=true)
    public Result result(UUID operationId) {
        authorization.requireRead();
        var receipt=operations.findById(operationId.toString()).filter(r->r.belongsTo(authorization.owner())).orElseThrow(this::notFound);
        return mapper.readValue(receipt.getResultJson(),Result.class);
    }

    private <T> Selection<T> applyChanges(Selection<T> selection,List<Change<T>> changes,
            java.util.function.Function<Change<T>,Reference> upsert) {
        var seen=new HashSet<String>();
        for(var change:changes) {
            String key=change.existing()==null ? "draft:"+change.draftKey() : "id:"+change.existing().id();
            if(!seen.add(key)) throw error(HttpStatus.BAD_REQUEST,"DUPLICATE_WIZARD_CHANGE","Aynı tanım için birden fazla işlem gönderilemez.");
            if(selection.existing()!=null && change.existing()!=null && selection.existing().id()==change.existing().id()) {
                if(!selection.existing().version().equals(change.existing().version())) throw stale();
            }
        }
        Selection<T> result=selection;
        for(var change:changes) {
            var saved=upsert.apply(change);
            if((selection.existing()!=null && change.existing()!=null && selection.existing().id()==change.existing().id())
                    || (selection.draftKey()!=null && selection.draftKey().equals(change.draftKey()))) result=new Selection<>(saved,null);
        }
        if(result.draftKey()!=null) throw error(HttpStatus.BAD_REQUEST,"WIZARD_DRAFT_NOT_FOUND","Seçilen yeni tanım taslak değişikliklerde bulunamadı.");
        return result;
    }

    private <T> void validateSinglePattern(String type,long existingCount,Selection<T> selection,List<Change<T>> changes,List<Reference> deletions) {
        long additions=changes.stream().filter(change->change.existing()==null).count() + (selection.create()!=null ? 1 : 0);
        if(existingCount-deletions.size()+additions>1)
            throw error(HttpStatus.CONFLICT,"WIZARD_PATTERN_LIMIT",type+" için yalnızca bir şablon kullanılabilir. Mevcut tanımı düzenleyin veya tanım yoksa yeni tanım hazırlayın.");
    }

    private <T> void validateDeletions(Selection<T> selection,List<Change<T>> changes,List<Reference> deletions) {
        var seen=new HashSet<Long>();
        for(var ref:deletions) {
            if(!seen.add(ref.id()) || changes.stream().anyMatch(change->change.existing()!=null && change.existing().id()==ref.id()))
                throw error(HttpStatus.BAD_REQUEST,"DUPLICATE_WIZARD_CHANGE","Aynı şablon için birden fazla işlem gönderilemez.");
            if(selection.existing()!=null && selection.existing().id()==ref.id())
                throw error(HttpStatus.BAD_REQUEST,"WIZARD_SELECTED_DELETED","Kaldırılacak şablon seçili olamaz. Mevcut başka bir şablon seçin veya yeni tanım hazırlayın.");
        }
    }

    private void lockChanges(Input input,Changes changes) {
        var serviceIds=new TreeSet<Long>(); var usageIds=new TreeSet<Long>(); var clientIds=new TreeSet<Long>();
        addId(serviceIds,input.externalService().existing()); addId(clientIds,input.client().existing()); addId(usageIds,input.usage().existing());
        for(var change:changes.externalServices()) addId(serviceIds,change.existing());
        for(var change:changes.clients()) addId(clientIds,change.existing());
        for(var change:changes.usages()) addId(usageIds,change.existing());
        var requestIds=new TreeSet<Long>(); var responseIds=new TreeSet<Long>();
        addId(requestIds,input.requestPattern().existing()); addId(responseIds,input.responsePattern().existing());
        for(var change:changes.requestPatterns()) addId(requestIds,change.existing());
        for(var change:changes.responsePatterns()) addId(responseIds,change.existing());
        for(var ref:changes.requestPatternDeletions()) addId(requestIds,ref);
        for(var ref:changes.responsePatternDeletions()) addId(responseIds,ref);
        for(long id:requestIds) usageIds.add(requests.findUsageId(id).orElseThrow(this::stale));
        for(long id:responseIds) usageIds.add(responses.findUsageId(id).orElseThrow(this::stale));
        var expected=new HashMap<Long,Long>();
        for(long id:usageIds) { long service=usages.findExternalServiceId(id).orElseThrow(this::stale); expected.put(id,service); serviceIds.add(service); }
        for(long id:serviceIds) services.findLockedById(id).orElseThrow(this::stale);
        for(long id:usageIds) {
            var usage=usages.findLockedById(id).orElseThrow(this::stale);
            if(!usage.getExternalService().getId().equals(expected.get(id))) throw stale();
        }
        for(long id:clientIds) clients.findLockedById(id).orElseThrow(this::stale);
    }
    private void addId(Set<Long> ids,Reference reference) { if(reference!=null) ids.add(reference.id()); }
    private void checkUsagePair(long id,long client,long service) {
        var usage=usages.findLockedById(id).orElseThrow(this::stale);
        if(usage.getClientSystem().getId()!=client || usage.getExternalService().getId()!=service) throw mismatch();
    }

    private long resolveService(Selection<ExternalServiceDtos.Input> selection) {
        if(selection.create()!=null) return serviceAdmin.create(selection.create()).id();
        var reference=selection.existing();
        var service=services.findLockedById(reference.id()).orElseThrow(this::stale);
        version(service.getVersion(),reference,"Dış Servis"); return service.getId();
    }
    private long resolveClient(Selection<ClientSystemDtos.Input> selection) {
        if(selection.create()!=null) return clientAdmin.create(selection.create()).id();
        var reference=selection.existing();
        var client=clients.findLockedById(reference.id()).orElseThrow(this::stale);
        version(client.getVersion(),reference,"Client"); return client.getId();
    }
    private long resolveUsage(Selection<Usage> selection,long client,long service) {
        if(selection.create()!=null) {
            var value=selection.create();
            return usageAdmin.create(new ServiceUsageDtos.Input(client,service,value.cacheSeconds(),value.connectTimeout(),value.socketTimeout(),null)).id();
        }
        var reference=selection.existing();
        var usage=usages.findLockedById(reference.id()).orElseThrow(this::stale);
        version(usage.getVersion(),reference,"Bayatlama");
        if(usage.getClientSystem().getId()!=client || usage.getExternalService().getId()!=service) throw mismatch();
        if(usages.findPairIds(client,service).size()!=1) throw error(HttpStatus.CONFLICT,"USAGE_AMBIGUOUS","Bu Client ve Dış Servis için birden fazla bayatlama tanımı var. Önce Bayatlama ekranından düzenleyin.");
        return usage.getId();
    }
    private long resolveRequest(Selection<RequestPattern> selection,long client,long service,long usage) {
        if(selection.create()!=null) return requestAdmin.create(new RequestPatternDtos.Input(client,service,selection.create().itemPath(),null)).id();
        var reference=selection.existing();
        var pattern=requests.findLockedById(reference.id()).orElseThrow(this::stale);
        version(pattern.getVersion(),reference,"İstek Şablonu");
        if(pattern.getCacheDefinition().getServiceUsage().getId()!=usage) throw mismatch();
        return pattern.getId();
    }
    private long resolveResponse(Selection<ResponsePattern> selection,long client,long service,long usage) {
        if(selection.create()!=null) {
            var value=selection.create();
            return responseAdmin.create(new ResponsePatternDtos.Input(client,service,value.itemPath(),value.itemPathValues(),null)).id();
        }
        var reference=selection.existing();
        var pattern=responses.findLockedById(reference.id()).orElseThrow(this::stale);
        version(pattern.getVersion(),reference,"Yanıt Şablonu");
        if(pattern.getCacheDefinition().getServiceUsage().getId()!=usage) throw mismatch();
        return pattern.getId();
    }
    private void version(long actual,Reference reference,String name) {
        if(actual!=reference.version()) throw error(HttpStatus.CONFLICT,"WIZARD_SELECTION_CHANGED",name+" tanımı değişti. İlgili adıma dönüp güncel tanımı yeniden seçin; taslağınız korunuyor.");
    }
    private String fingerprint(Input input) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsString(input).getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
    private ProxyException stale() { return error(HttpStatus.CONFLICT,"WIZARD_SELECTION_CHANGED","Seçilen tanım artık mevcut değil. İlgili adıma dönüp tanımı yeniden seçin."); }
    private ProxyException mismatch() { return error(HttpStatus.CONFLICT,"WIZARD_RELATION_MISMATCH","Seçilen bayatlama ve şablon tanımları aynı Client ve Dış Servise ait olmalıdır."); }
    private ProxyException notFound() { return error(HttpStatus.NOT_FOUND,"WIZARD_OPERATION_NOT_FOUND","Tamamlanmış işlem bulunamadı."); }
    private ProxyException error(HttpStatus status,String code,String message) { return new ProxyException(status,code,message); }
}

package com.example.cacher.agent;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.*;
import com.example.cacher.entity.*;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.*;
import com.example.cacher.service.*;
import jakarta.persistence.*;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.time.Clock;
import java.util.*;

/** Immutable proposals. Definition writes occur only inside a checker's approval transaction. */
@Service
public class DefinitionChangeService {
    public enum Action { CREATE, UPDATE, DELETE, WIZARD }
    public record Snapshot(OperationType type,long id,long version,JsonNode value) {}
    public record Proposal(OperationType type,Action action,Long targetId,Long version,JsonNode input,List<Snapshot> snapshots) {}
    public record Submission(UUID operationId,String requestId,ChangeStatus status,OperationType operationType) {}
    @PersistenceContext private EntityManager em;
    private final CacheChangeRepository changes;
    private final ServiceUsageRepository usages;
    private final ResponseItemPathValueRepository values;
    private final ClientSystemAdminService clients;
    private final ExternalServiceAdminService services;
    private final ServiceUsageAdminService usageAdmin;
    private final RequestPatternAdminService requests;
    private final ResponsePatternAdminService responses;
    private final CacheWizardService wizard;
    private final AgentAuthorization auth;
    private final Validator validator;
    private final JsonMapper mapper;
    private final Clock clock;
    private final ChangeRequestProperties properties;
    public DefinitionChangeService(CacheChangeRepository changes,ServiceUsageRepository usages,ResponseItemPathValueRepository values,
            ClientSystemAdminService clients,ExternalServiceAdminService services,ServiceUsageAdminService usageAdmin,
            RequestPatternAdminService requests,ResponsePatternAdminService responses,CacheWizardService wizard,
            AgentAuthorization auth,Validator validator,JsonMapper mapper,Clock clock,ChangeRequestProperties properties) {
        this.changes=changes; this.usages=usages; this.values=values; this.clients=clients; this.services=services;
        this.usageAdmin=usageAdmin; this.requests=requests; this.responses=responses; this.wizard=wizard;
        this.auth=auth; this.validator=validator; this.mapper=mapper; this.clock=clock; this.properties=properties;
    }
    @Transactional
    public Submission submit(OperationType type,Action action,Long id,Long version,Object input,UUID operationId) {
        auth.requireUpdate();
        if(type==null || type==OperationType.CACHE_CONTENT || action==null || (type==OperationType.CACHE_WIZARD)!=(action==Action.WIZARD))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_DEFINITION_REQUEST","İşlem tipi geçersiz.");
        if((action==Action.UPDATE || action==Action.DELETE) && (id==null || id<=0 || version==null || version<0))
            throw error(HttpStatus.BAD_REQUEST,"VERSION_REQUIRED","Kayıt kimliği ve sürümü gerekli.");
        if(action!=Action.DELETE && (input==null || !validator.validate(input).isEmpty()))
            throw error(HttpStatus.BAD_REQUEST,"INVALID_DEFINITION_REQUEST","Tanım alanlarını kontrol edin.");
        UUID key=operationId==null ? UUID.randomUUID() : operationId;
        JsonNode content=json(input);
        var previous=changes.findById(key.toString());
        if(previous.isPresent()) {
            var old=previous.get();
            if(!old.ownedBy(auth.owner()) || old.definitionPayload==null) throw notFound();
            var proposal=mapper.readValue(old.definitionPayload,Proposal.class);
            if(proposal.type()!=type || proposal.action()!=action || !Objects.equals(proposal.targetId(),id)
                    || !Objects.equals(proposal.version(),version) || !proposal.input().equals(content))
                throw error(HttpStatus.CONFLICT,"DEFINITION_REQUEST_CHANGED","Bu işlem numarası başka bir talep için kullanılmış.");
            return receipt(old);
        }
        var snapshots=new LinkedHashMap<String,Snapshot>();
        JsonNode before,after;
        if(action==Action.WIZARD) {
            var plan=(CacheWizardDtos.Input)input;
            if(plan.changes()!=null && (!plan.changes().requestPatternDeletions().isEmpty() || !plan.changes().responsePatternDeletions().isEmpty()))
                throw error(HttpStatus.BAD_REQUEST,"WIZARD_DELETION_NOT_ALLOWED","Wizard üzerinden şablon kaldırılamaz. Ekleme veya güncelleme yapın ve her şablon adımında bir kayıt seçin.");
            var preview=wizardPreview(plan,snapshots);
            before=preview.get(0); after=preview.get(1);
        } else {
            if(action==Action.DELETE) {
                switch(type) {
                    case CLIENT_DEFINITION -> clients.validateDeletion(id,version);
                    case EXTERNAL_SERVICE_DEFINITION -> services.validateDeletion(id,version);
                    case STALENESS_DEFINITION -> usageAdmin.validateDeletion(id,version);
                    default -> { }
                }
            }
            Snapshot current=id==null ? null : capture(type,id,snapshots);
            if(current!=null && current.version()!=version) throw stale();
            if(action!=Action.DELETE) {
                validateInput(type,content);
                dependencies(type,content,snapshots);
            }
            before=current==null ? mapper.nullNode() : current.value();
            after=action==Action.DELETE ? mapper.nullNode() : content;
        }
        if(before.equals(after)) throw error(HttpStatus.CONFLICT,"NO_DEFINITION_CHANGE","Oluşturmak istediğiniz tanım zaten mevcuttur, değişiklik yaparak tekrar deneyiniz");
        var owner=auth.owner();
        var change=new CacheChange();
        change.id=key.toString(); change.operationType=type; change.actor=owner.subject(); change.actorIssuer=owner.issuer();
        change.actorName=auth.displayName(); change.reason=type.label()+" · "+actionLabel(action);
        change.beforeContent=mapper.writeValueAsString(before); change.afterContent=mapper.writeValueAsString(after);
        change.definitionPayload=mapper.writeValueAsString(new Proposal(type,action,id,version,content,List.copyOf(snapshots.values())));
        change.createdAt=clock.instant(); change.submittedAt=change.createdAt; change.expiresAt=change.createdAt.plus(properties.approvalTtl());
        change.status=ChangeStatus.PENDING_APPROVAL;
        em.persist(change); em.flush();
        return receipt(change);
    }
    @Transactional(readOnly=true)
    public Submission result(UUID operationId) {
        auth.requireUpdate();
        return receipt(changes.findById(operationId.toString()).filter(c->c.definitionPayload!=null && c.ownedBy(auth.owner())).orElseThrow(this::notFound));
    }
    // Called by ChangeRequestService after ownership, permission, expiry and request-version checks.
    @Transactional
    public void apply(CacheChange change) {
        auth.requireApprove();
        if(change.ownedBy(auth.owner()) || change.status!=ChangeStatus.PENDING_APPROVAL || !change.expiresAt.isAfter(clock.instant()))
            throw error(HttpStatus.FORBIDDEN,"DEFINITION_APPROVAL_REQUIRED","Talep farklı bir yetkili kullanıcı tarafından onaylanmalıdır.");
        var plan=mapper.readValue(change.definitionPayload,Proposal.class);
        if(plan.type()!=change.operationType) throw error(HttpStatus.CONFLICT,"DEFINITION_REQUEST_CHANGED","Talep içeriği tutarsız.");
        // Fixed service -> usage -> client -> pattern lock order, shared with definition/proxy services.
        var sorted=plan.snapshots().stream().sorted(Comparator.comparingInt((Snapshot s)->lockOrder(s.type())).thenComparingLong(Snapshot::id)).toList();
        for(var snapshot:sorted) {
            Object entity=em.find(entityType(snapshot.type()),snapshot.id(),LockModeType.PESSIMISTIC_WRITE);
            if(entity==null) throw stale();
            em.refresh(entity,LockModeType.PESSIMISTIC_WRITE);
        }
        for(var snapshot:sorted) {
            var actual=capture(snapshot.type(),snapshot.id(),new LinkedHashMap<>());
            if(actual.version()!=snapshot.version() || !actual.value().equals(snapshot.value())) throw stale();
        }
        if(plan.action()==Action.WIZARD) { wizard.save(mapper.treeToValue(plan.input(),CacheWizardDtos.Input.class)); return; }
        long id=plan.targetId()==null?0:plan.targetId();
        boolean create=plan.action()==Action.CREATE, delete=plan.action()==Action.DELETE;
        switch(plan.type()) {
            case CLIENT_DEFINITION -> { if(delete) clients.delete(id,plan.version()); else {var value=mapper.treeToValue(plan.input(),ClientSystemDtos.Input.class); if(create) clients.create(value); else clients.update(id,value);} }
            case EXTERNAL_SERVICE_DEFINITION -> { if(delete) services.delete(id,plan.version()); else {var value=mapper.treeToValue(plan.input(),ExternalServiceDtos.Input.class); if(create) services.create(value); else services.update(id,value);} }
            case STALENESS_DEFINITION -> { if(delete) usageAdmin.delete(id,plan.version()); else {var value=mapper.treeToValue(plan.input(),ServiceUsageDtos.Input.class); if(create) usageAdmin.create(value); else usageAdmin.update(id,value);} }
            case REQUEST_TEMPLATE -> { if(delete) requests.delete(id,plan.version()); else {var value=mapper.treeToValue(plan.input(),RequestPatternDtos.Input.class); if(create) requests.create(value); else requests.update(id,value);} }
            case RESPONSE_TEMPLATE -> { if(delete) responses.delete(id,plan.version()); else {var value=mapper.treeToValue(plan.input(),ResponsePatternDtos.Input.class); if(create) responses.create(value); else responses.update(id,value);} }
            default -> throw error(HttpStatus.BAD_REQUEST,"INVALID_DEFINITION_REQUEST","İşlem tipi geçersiz.");
        }
    }
    private Snapshot capture(OperationType type,long id,Map<String,Snapshot> captured) {
        String key=type+":"+id;
        if(captured.containsKey(key)) return captured.get(key);
        Object entity=em.find(entityType(type),id);
        if(entity==null) throw stale();
        Object value; long version;
        switch(type) {
            case CLIENT_DEFINITION -> {var c=(ClientSystem)entity; version=c.getVersion(); value=new ClientSystemDtos.Input(c.getCode(),c.getName(),version);}
            case EXTERNAL_SERVICE_DEFINITION -> {var s=(ExternalService)entity; version=s.getVersion(); value=new ExternalServiceDtos.Input(s.getCode(),s.getName(),s.getUrl(),version);}
            case STALENESS_DEFINITION -> {var u=(ServiceUsage)entity; version=u.getVersion(); value=new ServiceUsageDtos.Input(u.getClientSystem().getId(),u.getExternalService().getId(),u.getRetentionIntervalDuration(),u.getConnectTimeout(),u.getSocketTimeout(),version);}
            case REQUEST_TEMPLATE -> {var p=(RequestKeyPattern)entity;var u=p.getCacheDefinition().getServiceUsage();version=p.getVersion();value=new RequestPatternDtos.Input(u.getClientSystem().getId(),u.getExternalService().getId(),p.getItemPath(),version);capture(OperationType.STALENESS_DEFINITION,u.getId(),captured);}
            case RESPONSE_TEMPLATE -> {var p=(ResponseKeyPattern)entity;var u=p.getCacheDefinition().getServiceUsage();version=p.getVersion();value=new ResponsePatternDtos.Input(u.getClientSystem().getId(),u.getExternalService().getId(),p.getItemPath(),values.findByResponseKeyPatternIdOrderByIdAsc(id).stream().map(ResponseItemPathValue::getItemPathValue).toList(),version);capture(OperationType.STALENESS_DEFINITION,u.getId(),captured);}
            default -> throw new IllegalArgumentException("Not a definition");
        }
        var snapshot=new Snapshot(type,id,version,json(value)); captured.put(key,snapshot);
        if(type==OperationType.STALENESS_DEFINITION) dependencies(type,snapshot.value(),captured);
        return snapshot;
    }
    private void dependencies(OperationType type,JsonNode input,Map<String,Snapshot> captured) {
        if(type==OperationType.STALENESS_DEFINITION || type==OperationType.REQUEST_TEMPLATE || type==OperationType.RESPONSE_TEMPLATE) {
            long client=input.get("clientId").asLong(), service=input.get("externalServiceId").asLong();
            capture(OperationType.CLIENT_DEFINITION,client,captured); capture(OperationType.EXTERNAL_SERVICE_DEFINITION,service,captured);
            if(type!=OperationType.STALENESS_DEFINITION) {
                var ids=usages.findPairIds(client,service);
                if(ids.size()!=1) throw error(HttpStatus.CONFLICT,"USAGE_REQUIRED","Client ve servis için tek bir Bayatlama bulunmalıdır.");
                capture(OperationType.STALENESS_DEFINITION,ids.getFirst(),captured);
            }
        }
    }
    private void validateInput(OperationType type,JsonNode input) {
        if(type==OperationType.EXTERNAL_SERVICE_DEFINITION) {
            try { var uri=java.net.URI.create(input.get("url").asText());
                if(!List.of("http","https").contains(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null || uri.getFragment()!=null || uri.getPort()==0) throw new IllegalArgumentException();
            } catch(Exception e) {throw error(HttpStatus.BAD_REQUEST,"INVALID_SERVICE_URL","Geçerli bir http/https URL girin.");}
        }
        if(type==OperationType.REQUEST_TEMPLATE || type==OperationType.RESPONSE_TEMPLATE) {
            try {
                var expression=PatternExpression.compile(input.get("itemPath").asText(),1);
                if(type==OperationType.RESPONSE_TEMPLATE) for(var value:input.get("itemPathValues")) expression.expectedValues(value.asText());
            } catch(ProxyException ex) {throw error(HttpStatus.BAD_REQUEST,"INVALID_ITEM_PATH",ex.getMessage());}
        }
    }
    private List<JsonNode> wizardPreview(CacheWizardDtos.Input input,Map<String,Snapshot> snapshots) {
        var changes=input.changes()==null?new CacheWizardDtos.Changes(null,null,null,null,null):input.changes();
        var before=new LinkedHashMap<String,Object>(); var after=new LinkedHashMap<String,Object>();
        previewStep(OperationType.CLIENT_DEFINITION,input.client(),changes.clients(),List.of(),snapshots,before,after);
        previewStep(OperationType.EXTERNAL_SERVICE_DEFINITION,input.externalService(),changes.externalServices(),List.of(),snapshots,before,after);
        previewStep(OperationType.STALENESS_DEFINITION,input.usage(),changes.usages(),List.of(),snapshots,before,after);
        previewStep(OperationType.REQUEST_TEMPLATE,input.requestPattern(),changes.requestPatterns(),changes.requestPatternDeletions(),snapshots,before,after);
        previewStep(OperationType.RESPONSE_TEMPLATE,input.responsePattern(),changes.responsePatterns(),changes.responsePatternDeletions(),snapshots,before,after);
        return List.of(json(before),json(after));
    }
    private <T> void previewStep(OperationType type,CacheWizardDtos.Selection<T> selection,List<CacheWizardDtos.Change<T>> edits,
            List<CacheWizardDtos.Reference> deletions,Map<String,Snapshot> snapshots,Map<String,Object> before,Map<String,Object> after) {
        var originals=new LinkedHashMap<String,Object>(); var proposed=new LinkedHashMap<String,Object>();
        if(selection.existing()!=null) {
            var ref=selection.existing();var snapshot=capture(type,ref.id(),snapshots);checkVersion(snapshot,ref);
            originals.put("#"+ref.id(),wizardValue(type,snapshot.value())); proposed.put("#"+ref.id(),wizardValue(type,snapshot.value()));
        }
        if(selection.create()!=null) {var value=json(selection.create());validateInput(type,value);proposed.put("Yeni",wizardValue(type,value));}
        var seen=new HashSet<String>();
        for(var edit:edits) {
            String key=edit.existing()==null ? "Yeni:"+edit.draftKey() : "#"+edit.existing().id();
            if(!seen.add(key)) throw error(HttpStatus.BAD_REQUEST,"DUPLICATE_WIZARD_CHANGE","Aynı tanım için birden fazla işlem gönderilemez.");
            if(edit.existing()!=null) {var s=capture(type,edit.existing().id(),snapshots);checkVersion(s,edit.existing());originals.put(key,wizardValue(type,s.value()));}
            var value=json(edit.value());validateInput(type,value);proposed.put(key,wizardValue(type,value));
        }
        if(selection.draftKey()!=null && edits.stream().noneMatch(e->selection.draftKey().equals(e.draftKey())))
            throw error(HttpStatus.BAD_REQUEST,"WIZARD_DRAFT_NOT_FOUND","Seçilen taslak bulunamadı.");
        for(var ref:deletions) {
            String key="#"+ref.id();
            if(!seen.add(key) || (selection.existing()!=null && selection.existing().id()==ref.id()))
                throw error(HttpStatus.BAD_REQUEST,"DUPLICATE_WIZARD_CHANGE","Seçili veya güncellenen tanım kaldırılamaz.");
            var s=capture(type,ref.id(),snapshots);checkVersion(s,ref); originals.put(key,wizardValue(type,s.value()));proposed.put(key,null);
        }
        before.put(type.label(),originals);after.put(type.label(),proposed);
    }
    // Normalize integral JSON node types across the persisted JSON round trip (int vs long).
    private JsonNode json(Object value) {return mapper.readTree(mapper.writeValueAsString(value));}
    private JsonNode wizardValue(OperationType type,JsonNode value) {
        var result=value.deepCopy();
        if(result instanceof tools.jackson.databind.node.ObjectNode node) {
            node.remove("version"); node.remove("clientId"); node.remove("externalServiceId");
        }
        return result;
    }
    private void checkVersion(Snapshot snapshot,CacheWizardDtos.Reference ref) {if(snapshot.version()!=ref.version()) throw stale();}
    private int lockOrder(OperationType type) {return switch(type) {case EXTERNAL_SERVICE_DEFINITION->0;case STALENESS_DEFINITION->1;case CLIENT_DEFINITION->2;case REQUEST_TEMPLATE->3;case RESPONSE_TEMPLATE->4;default->5;};}
    private Class<?> entityType(OperationType type) {return switch(type) {case CLIENT_DEFINITION->ClientSystem.class;case EXTERNAL_SERVICE_DEFINITION->ExternalService.class;case STALENESS_DEFINITION->ServiceUsage.class;case REQUEST_TEMPLATE->RequestKeyPattern.class;case RESPONSE_TEMPLATE->ResponseKeyPattern.class;default->throw new IllegalArgumentException("Not a definition");};}
    private Submission receipt(CacheChange c) {return new Submission(UUID.fromString(c.id),c.id,c.expiresAt.isAfter(clock.instant()) || c.status!=ChangeStatus.PENDING_APPROVAL ? c.status : ChangeStatus.EXPIRED,c.operationType);}
    private String actionLabel(Action action) {return switch(action) {case CREATE->"Ekleme";case UPDATE->"Güncelleme";case DELETE->"Silme";case WIZARD->"Tanım işlemleri";};}
    private ProxyException stale() {return error(HttpStatus.CONFLICT,"DEFINITION_CHANGED","Tanım veya ilişkili kayıt değişti/silindi. Güncel bilgilerle yeni talep oluşturun.");}
    private ProxyException notFound() {return error(HttpStatus.NOT_FOUND,"DEFINITION_REQUEST_NOT_FOUND","Tanım talebi bulunamadı.");}
    private ProxyException error(HttpStatus status,String code,String message) {return new ProxyException(status,code,message);}
}

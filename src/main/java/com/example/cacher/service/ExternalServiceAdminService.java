package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.ExternalServiceDtos.*;
import com.example.cacher.entity.ExternalService;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.ExternalServiceRepository;
import com.example.cacher.repository.ServiceUsageRepository;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExternalServiceAdminService {
    private final ExternalServiceRepository services;
    private final ServiceUsageRepository usages;
    private final AgentAuthorization authorization;
    public ExternalServiceAdminService(ExternalServiceRepository services, ServiceUsageRepository usages, AgentAuthorization authorization) {
        this.services = services; this.usages = usages; this.authorization = authorization;
    }
    @Transactional(readOnly=true)
    public Listing list(String code, int page) {
        authorization.requireRead();
        if (page < 0) throw new ProxyException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Sayfa numarası negatif olamaz.");
        var pageable = PageRequest.of(page, 25, Sort.by("id").descending());
        var result = code == null || code.isBlank() ? services.findAll(pageable) : services.findByCodeContainingIgnoreCase(code.strip().toUpperCase(java.util.Locale.ROOT), pageable);
        return new Listing(result.stream().map(this::row).toList(), result.getTotalElements(), result.getTotalPages(), page);
    }
    @Transactional
    public Row create(Input input) {
        authorization.requireUpdate();
        validateUrl(input.url());
        checkDuplicate(input.code(), 0L);
        return row(services.saveAndFlush(new ExternalService(input.code(), input.name(), input.url())));
    }
    @Transactional
    public Row update(long id, Input input) {
        authorization.requireUpdate();
        var service = lock(id, input.version());
        validateUrl(input.url());
        checkDuplicate(input.code(), id);
        service.configure(input.code(), input.name(), input.url());
        return row(services.saveAndFlush(service));
    }
    @Transactional
    public void delete(long id, long version) {
        authorization.requireUpdate();
        var service = requireDeletable(id, version);
        services.delete(service); services.flush();
    }
    @Transactional
    public void validateDeletion(long id, long version) {
        authorization.requireUpdate();
        requireDeletable(id, version);
    }
    private ExternalService requireDeletable(long id, long version) {
        var service = lock(id, version);
        if (usages.existsByExternalServiceId(id)) throw new ProxyException(HttpStatus.CONFLICT, "SERVICE_IN_USE",
                "Bu Dış servis bayatlama tanımlarında kullanılıyor. Silmeden önce ilgili tanımları kaldırın.");
        return service;
    }
    private ExternalService lock(long id, Long version) {
        if (version == null) throw new ProxyException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Kayıt sürümü gerekli.");
        var service = services.findLockedById(id).orElseThrow(() -> new ProxyException(HttpStatus.NOT_FOUND, "SERVICE_NOT_FOUND", "Dış servis bulunamadı."));
        if (service.getVersion() != version) throw new ProxyException(HttpStatus.CONFLICT, "SERVICE_CHANGED", "Kayıt başka bir işlemde değişti. Listeyi yenileyip tekrar deneyin.");
        return service;
    }
    private void validateUrl(String value) {
        try {
            var uri = java.net.URI.create(value);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawFragment() == null
                    && (uri.getPort() == -1 || (uri.getPort() > 0 && uri.getPort() <= 65535))) return;
        } catch (IllegalArgumentException | NullPointerException ignored) { }
        throw new ProxyException(HttpStatus.BAD_REQUEST, "INVALID_SERVICE_URL", "URL, http:// veya https:// ile başlayan geçerli bir servis adresi olmalıdır; kullanıcı bilgisi ve fragment içermemelidir.");
    }
    private void checkDuplicate(String code, long id) {
        if (services.existsByCodeIgnoreCaseAndIdNot(code.toUpperCase(java.util.Locale.ROOT), id)) throw new ProxyException(HttpStatus.CONFLICT, "SERVICE_EXISTS", "Bu Code ile tanımlı bir dış servis zaten var.");
    }
    private Row row(ExternalService service) { return new Row(service.getId(), service.getVersion(), service.getCode(), service.getName(), service.getUrl()); }
}

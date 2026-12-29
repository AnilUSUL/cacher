package com.example.cacher.service;

import com.example.cacher.agent.security.AgentAuthorization;
import com.example.cacher.dto.ClientSystemDtos.*;
import com.example.cacher.entity.ClientSystem;
import com.example.cacher.exception.ProxyException;
import com.example.cacher.repository.ClientSystemRepository;
import com.example.cacher.repository.ServiceUsageRepository;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientSystemAdminService {
    private final ClientSystemRepository clients;
    private final ServiceUsageRepository usages;
    private final AgentAuthorization authorization;
    public ClientSystemAdminService(ClientSystemRepository clients, ServiceUsageRepository usages, AgentAuthorization authorization) {
        this.clients = clients; this.usages = usages; this.authorization = authorization;
    }
    @Transactional(readOnly=true)
    public Listing list(String code, int page) {
        authorization.requireRead();
        if (page < 0) throw new ProxyException(HttpStatus.BAD_REQUEST, "INVALID_PAGE", "Sayfa numarası negatif olamaz.");
        var pageable = PageRequest.of(page, 25, Sort.by("id").descending());
        var result = code == null || code.isBlank() ? clients.findAll(pageable) : clients.findByCodeContainingIgnoreCase(code.strip(), pageable);
        return new Listing(result.stream().map(this::row).toList(), result.getTotalElements(), result.getTotalPages(), page);
    }
    @Transactional
    public Row create(Input input) {
        authorization.requireUpdate();
        checkDuplicate(input.code(), 0L);
        return row(clients.saveAndFlush(new ClientSystem(input.code(), input.name())));
    }
    @Transactional
    public Row update(long id, Input input) {
        authorization.requireUpdate();
        var client = lock(id, input.version());
        checkDuplicate(input.code(), id);
        client.configure(input.code(), input.name());
        return row(clients.saveAndFlush(client));
    }
    @Transactional
    public void delete(long id, long version) {
        authorization.requireUpdate();
        var client = requireDeletable(id, version);
        clients.delete(client); clients.flush();
    }
    @Transactional
    public void validateDeletion(long id, long version) {
        authorization.requireUpdate();
        requireDeletable(id, version);
    }
    private ClientSystem requireDeletable(long id, long version) {
        var client = lock(id, version);
        if (usages.existsByClientSystemId(id)) throw new ProxyException(HttpStatus.CONFLICT, "CLIENT_IN_USE",
                "Bu Client bayatlama tanımlarında kullanılıyor. Silmeden önce ilgili tanımları kaldırın.");
        return client;
    }
    private ClientSystem lock(long id, Long version) {
        if (version == null) throw new ProxyException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Kayıt sürümü gerekli.");
        var client = clients.findLockedById(id).orElseThrow(() -> new ProxyException(HttpStatus.NOT_FOUND, "CLIENT_NOT_FOUND", "Client bulunamadı."));
        if (client.getVersion() != version) throw new ProxyException(HttpStatus.CONFLICT, "CLIENT_CHANGED", "Kayıt başka bir işlemde değişti. Listeyi yenileyip tekrar deneyin.");
        return client;
    }
    private void checkDuplicate(String code, long id) {
        if (clients.existsByCodeIgnoreCaseAndIdNot(code, id)) throw new ProxyException(HttpStatus.CONFLICT, "CLIENT_EXISTS", "Bu Code ile tanımlı bir Client zaten var.");
    }
    private Row row(ClientSystem client) { return new Row(client.getId(), client.getVersion(), client.getCode(), client.getName()); }
}

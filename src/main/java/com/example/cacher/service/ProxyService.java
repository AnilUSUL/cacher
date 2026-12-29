package com.example.cacher.service;
import com.example.cacher.dto.*;
import com.example.cacher.exception.ProxyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
@Service
public class ProxyService {
    private final RequestLogService logs;
    private final CachedInvocationService invocations;
    public ProxyService(RequestLogService logs, CachedInvocationService invocations) { this.logs = logs; this.invocations = invocations; }
    public ProxyResponse execute(String clientCode, String serviceCode, ProxyRequest request) {
        var recorded = logs.record(clientCode, serviceCode, request);
        if (recorded.clientId() == null) throw new ProxyException(HttpStatus.NOT_FOUND, "CLIENT_NOT_FOUND", "İstemci bulunamadı.");
        return invocations.invoke(recorded.clientId(), serviceCode, request, recorded.logId());
    }
}

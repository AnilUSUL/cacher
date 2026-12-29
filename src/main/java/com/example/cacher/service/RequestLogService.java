package com.example.cacher.service;
import com.example.cacher.dto.ProxyRequest;
import com.example.cacher.entity.*;
import com.example.cacher.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
@Service
public class RequestLogService {
    private final RequestLogRepository logs;
    private final ClientSystemRepository clients;
    private final ObjectMapper mapper;
    private final Clock clock;
    public RequestLogService(RequestLogRepository logs, ClientSystemRepository clients, ObjectMapper mapper, Clock clock) {
        this.logs = logs; this.clients = clients; this.mapper = mapper; this.clock = clock;
    }
    public record RecordedRequest(Long clientId, RequestLogId logId) {}

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public RecordedRequest record(String clientCode, String serviceCode, ProxyRequest request) {
        ClientSystem client = clients.findByCode(clientCode).orElse(null);
        RequestLog log = logs.saveAndFlush(new RequestLog(clock.instant().truncatedTo(ChronoUnit.MICROS),
            mapper.writeValueAsString(request.body()), clientCode, serviceCode));
        return new RecordedRequest(client == null ? null : client.getId(), new RequestLogId(log.getId(), log.getQueryDate()));
    }
}

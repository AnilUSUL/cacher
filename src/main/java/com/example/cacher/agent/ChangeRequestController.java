package com.example.cacher.agent;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agent")
@ConditionalOnProperty(name="cacher.agent.enabled",havingValue="true")
public class ChangeRequestController {
    private final ChangeRequestService requests;
    public ChangeRequestController(ChangeRequestService requests) { this.requests=requests; }
    public record Approval(@NotNull @PositiveOrZero Long version,@Size(max=1000) String comment) {}
    public record Rejection(@NotNull @PositiveOrZero Long version,@NotBlank @Size(max=1000) String comment) {}
    @PostMapping("/previews/{id}/submit")
    public ChangeRequestService.Detail submit(@PathVariable String id) { return requests.submit(id); }
    @GetMapping("/change-requests")
    public ChangeRequestService.Results list(@RequestParam(defaultValue="MINE") ChangeRequestService.View view,
            @RequestParam(required=false) ChangeStatus status,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="25") int size,
            @RequestParam(required=false) String requestId,@RequestParam(required=false) String actorName,
            @RequestParam(required=false) String serviceName,
            @RequestParam(required=false) OperationType operationType,
            @RequestParam(defaultValue="requestedAt") CacheChangeSearch.SortField sortBy,
            @RequestParam(defaultValue="DESC") org.springframework.data.domain.Sort.Direction direction,
            @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate requestedFrom,
            @RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate requestedTo) {
        return requests.list(view,status,page,size,requestId,actorName,serviceName,sortBy,direction,requestedFrom,requestedTo,operationType);
    }
    @GetMapping("/change-requests/{id}")
    public ChangeRequestService.Detail get(@PathVariable String id) { return requests.get(id); }
    @PostMapping("/change-requests/{id}/approve")
    public ChangeRequestService.Detail approve(@PathVariable String id,@Valid @RequestBody Approval body) {
        return requests.approve(id,body.version(),body.comment());
    }
    @PostMapping("/change-requests/{id}/reject")
    public ChangeRequestService.Detail reject(@PathVariable String id,@Valid @RequestBody Rejection body) {
        return requests.reject(id,body.version(),body.comment());
    }
}

package com.example.cacher.controller;

import com.example.cacher.dto.ServiceUsageDtos.*;
import com.example.cacher.service.ServiceUsageAdminService;
import jakarta.validation.Valid;
import com.example.cacher.agent.DefinitionChangeService;
import com.example.cacher.agent.DefinitionChangeService.Submission;
import com.example.cacher.agent.DefinitionChangeService.Action;
import com.example.cacher.agent.OperationType;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agent/service-usages")
public class ServiceUsageAdminController {
    private final DefinitionChangeService proposals;
    private final ServiceUsageAdminService service;
    public ServiceUsageAdminController(ServiceUsageAdminService service,DefinitionChangeService proposals) {this.proposals=proposals; this.service=service;}
    @GetMapping public Listing list(@RequestParam(required=false) Long clientId,
            @RequestParam(required=false) Long externalServiceId,@RequestParam(defaultValue="0") int page) {
        return service.list(clientId,externalServiceId,page);
    }
    @GetMapping("/options") public Options options() {return service.options();}
    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED) public Submission create(@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.STALENESS_DEFINITION,Action.CREATE,null,null,input,operationId);}
    @PutMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED) public Submission update(@PathVariable long id,@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.STALENESS_DEFINITION,Action.UPDATE,id,input.version(),input,operationId);}
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED)
    public Submission delete(@PathVariable long id,@RequestParam long version,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.STALENESS_DEFINITION,Action.DELETE,id,version,null,operationId);}
}

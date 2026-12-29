package com.example.cacher.controller;

import com.example.cacher.dto.RequestPatternDtos.*;
import com.example.cacher.dto.ServiceUsageDtos.Options;
import com.example.cacher.service.RequestPatternAdminService;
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
@RequestMapping("/api/v1/agent/request-patterns")
public class RequestPatternAdminController {
    private final DefinitionChangeService proposals;
    private final RequestPatternAdminService service;
    private final ServiceUsageAdminService usages;
    public RequestPatternAdminController(RequestPatternAdminService service,ServiceUsageAdminService usages,DefinitionChangeService proposals) {this.proposals=proposals; this.service=service; this.usages=usages;}
    @GetMapping public Listing list(@RequestParam(required=false) Long clientId,@RequestParam(required=false) Long externalServiceId,@RequestParam(defaultValue="0") int page) {return service.list(clientId,externalServiceId,page);}
    @GetMapping("/options") public Options options() {return usages.options();}
    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED) public Submission create(@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.REQUEST_TEMPLATE,Action.CREATE,null,null,input,operationId);}
    @PutMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED) public Submission update(@PathVariable long id,@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.REQUEST_TEMPLATE,Action.UPDATE,id,input.version(),input,operationId);}
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED) public Submission delete(@PathVariable long id,@RequestParam long version,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.REQUEST_TEMPLATE,Action.DELETE,id,version,null,operationId);}
}

package com.example.cacher.controller;

import com.example.cacher.dto.CacheWizardDtos.Input;
import com.example.cacher.agent.DefinitionChangeService;
import com.example.cacher.agent.DefinitionChangeService.Submission;
import com.example.cacher.agent.DefinitionChangeService.Action;
import com.example.cacher.agent.OperationType;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/agent/cache-wizard")
public class CacheWizardController {
    private final DefinitionChangeService service;
    public CacheWizardController(DefinitionChangeService service) { this.service=service; }
    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
    public Submission save(@Valid @RequestBody Input input) {
        return service.submit(OperationType.CACHE_WIZARD,Action.WIZARD,null,null,input,input.operationId());
    }
    @GetMapping("/{operationId}") public Submission result(@PathVariable UUID operationId) { return service.result(operationId); }
}

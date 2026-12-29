package com.example.cacher.controller;

import com.example.cacher.dto.ExternalServiceDtos.*;
import com.example.cacher.service.ExternalServiceAdminService;
import jakarta.validation.Valid;
import com.example.cacher.agent.DefinitionChangeService;
import com.example.cacher.agent.DefinitionChangeService.Submission;
import com.example.cacher.agent.DefinitionChangeService.Action;
import com.example.cacher.agent.OperationType;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/agent/external-services")
public class ExternalServiceAdminController {
    private final DefinitionChangeService proposals;
    private final ExternalServiceAdminService service;
    public ExternalServiceAdminController(ExternalServiceAdminService service,DefinitionChangeService proposals) { this.proposals=proposals; this.service = service; }
    @GetMapping public Listing list(@RequestParam(required=false) String code, @RequestParam(defaultValue="0") int page) { return service.list(code, page); }
    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
    public Submission create(@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.EXTERNAL_SERVICE_DEFINITION,Action.CREATE,null,null,input,operationId);}
    @PutMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED) public Submission update(@PathVariable long id,@Valid @RequestBody Input input,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.EXTERNAL_SERVICE_DEFINITION,Action.UPDATE,id,input.version(),input,operationId);}
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.ACCEPTED)
    public Submission delete(@PathVariable long id,@RequestParam long version,@RequestHeader(value="X-Operation-Id",required=false) UUID operationId) {return proposals.submit(OperationType.EXTERNAL_SERVICE_DEFINITION,Action.DELETE,id,version,null,operationId);}
    // A concurrent create/reference can win after the friendly preflight checks.
    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ProblemDetail conflict() {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "Dış servis kodu zaten kullanılıyor veya kayıt başka bir tanımla ilişkili. Listeyi yenileyip kontrol edin.");
        problem.setTitle("SERVICE_CONFLICT"); problem.setProperty("code", "SERVICE_CONFLICT"); return problem;
    }
}

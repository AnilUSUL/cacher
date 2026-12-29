package com.example.cacher.controller;
import com.example.cacher.dto.*;
import com.example.cacher.service.ProxyService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
@RestController
@RequestMapping("/api/v1/service-calls")
public class ProxyController {
    private final ProxyService service;
    public ProxyController(ProxyService service) { this.service = service; }
    @PostMapping(value = "/{clientCode}/{serviceCode}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<byte[]> invoke(
            @PathVariable("clientCode") @NotBlank @Size(max = 64) String clientCode,
            @PathVariable("serviceCode") @NotBlank @Size(max = 64) String serviceCode,
            @Valid @RequestBody ProxyRequest request) {
        ProxyResponse response = service.execute(clientCode, serviceCode, request);
        return ResponseEntity.status(response.statusCode())
            .contentType(MediaType.parseMediaType(response.contentType()))
            .header("X-Cache", response.cached() ? "HIT" : "MISS")
            .cacheControl(CacheControl.noStore())
            .body(response.content().getBytes(StandardCharsets.UTF_8));
    }
}

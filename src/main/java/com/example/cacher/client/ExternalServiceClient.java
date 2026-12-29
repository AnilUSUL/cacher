package com.example.cacher.client;
import com.example.cacher.config.HttpProperties;
import com.example.cacher.dto.ProxyResponse;
import com.example.cacher.exception.ProxyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
@Component
public class ExternalServiceClient {
    private final HttpClient client;
    private final HttpProperties properties;
    public ExternalServiceClient(HttpClient client, HttpProperties properties) { this.client = client; this.properties = properties; }
    public ProxyResponse call(String url, String body) {
        try {
            URI uri = URI.create(url);
            if (!("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) {
                throw new IllegalArgumentException("Invalid service URL");
            }
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(properties.requestTimeout())
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ProxyException(HttpStatus.BAD_GATEWAY, "UPSTREAM_HTTP_ERROR", "Dış servis başarısız HTTP yanıtı döndü: " + response.statusCode());
            }
            String type = response.headers().firstValue("Content-Type").orElse("application/json");
            // Content is stored as Unicode text and returned as UTF-8 on both hits and misses.
            type = new MediaType(MediaType.parseMediaType(type), StandardCharsets.UTF_8).toString();
            if (type.length() > 255) throw new IllegalArgumentException("Content type too long");
            return new ProxyResponse(response.body(), response.statusCode(), type, false);
        } catch (HttpTimeoutException e) {
            throw new ProxyException(HttpStatus.GATEWAY_TIMEOUT, "UPSTREAM_TIMEOUT", "Dış servis zaman aşımına uğradı.", e);
        } catch (IOException e) {
            throw new ProxyException(HttpStatus.BAD_GATEWAY, "UPSTREAM_NETWORK_ERROR", "Dış servise bağlantı kurulamadı veya bağlantı kesildi.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProxyException(HttpStatus.SERVICE_UNAVAILABLE, "REQUEST_INTERRUPTED", "Servis çağrısı kesildi.", e);
        } catch (IllegalArgumentException e) {
            throw new ProxyException(HttpStatus.BAD_GATEWAY, "UPSTREAM_CONFIGURATION_ERROR", "Dış servis adresi veya yanıt tipi geçersiz.", e);
        }
    }
}

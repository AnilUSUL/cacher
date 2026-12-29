package com.example.cacher.config;
import org.springframework.context.annotation.*;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import java.net.http.HttpClient;
import java.time.Clock;
@Configuration
@EnableConfigurationProperties(HttpProperties.class)
public class ApplicationConfig {
    @Bean Clock clock() { return Clock.systemUTC(); }
    @Bean HttpClient httpClient(HttpProperties properties) {
        return HttpClient.newBuilder().connectTimeout(properties.connectTimeout())
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
}

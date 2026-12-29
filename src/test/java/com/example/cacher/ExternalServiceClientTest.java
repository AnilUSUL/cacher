package com.example.cacher;
import com.example.cacher.client.ExternalServiceClient;
import com.example.cacher.config.HttpProperties;
import com.example.cacher.exception.ProxyException;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.HttpClient;
import java.time.Duration;
import org.junit.jupiter.api.*;
import static org.assertj.core.api.Assertions.*;
class ExternalServiceClientTest {
    private HttpServer server;
    private String url;
    @BeforeEach void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        url = "http://127.0.0.1:" + server.getAddress().getPort();
        server.start();
    }
    @AfterEach void close() { server.stop(0); }
    private ExternalServiceClient client(Duration timeout) {
        return new ExternalServiceClient(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build(),
            new HttpProperties(Duration.ofSeconds(1), timeout));
    }
    @Test void returnsSuccessfulBodyAndStatus() {
        server.createContext("/", exchange -> {
            assertThat(exchange.getRequestMethod()).isEqualTo("POST");
            assertThat(new String(exchange.getRequestBody().readAllBytes())).isEqualTo("{}");
            byte[] data = "{\"ok\":true}".getBytes();
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(201, data.length);
            exchange.getResponseBody().write(data); exchange.close();
        });
        var result = client(Duration.ofSeconds(2)).call(url, "{}");
        assertThat(result.statusCode()).isEqualTo(201);
        assertThat(result.content()).isEqualTo("{\"ok\":true}");
    }
    @Test void nonSuccessIsRejected() {
        server.createContext("/", exchange -> { exchange.sendResponseHeaders(500, -1); exchange.close(); });
        assertThatThrownBy(() -> client(Duration.ofSeconds(2)).call(url, "{}"))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getCode()).isEqualTo("UPSTREAM_HTTP_ERROR"));
    }
    @Test void timeoutIsMappedTo504() {
        server.createContext("/", exchange -> {
            try { Thread.sleep(300); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        assertThatThrownBy(() -> client(Duration.ofMillis(50)).call(url, "{}"))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getStatus().value()).isEqualTo(504));
    }
    @Test void connectionFailureIsMappedTo502() {
        server.stop(0);
        assertThatThrownBy(() -> client(Duration.ofSeconds(1)).call(url, "{}"))
            .isInstanceOfSatisfying(ProxyException.class, e -> assertThat(e.getCode()).isEqualTo("UPSTREAM_NETWORK_ERROR"));
    }
}

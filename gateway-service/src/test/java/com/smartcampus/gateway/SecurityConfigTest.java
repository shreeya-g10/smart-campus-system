package com.smartcampus.gateway;

import io.github.resilience4j.timelimiter.TimeLimiterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cloud.circuitbreaker.resilience4j.ReactiveResilience4JCircuitBreakerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "eureka.client.enabled=false",
                "eureka.client.register-with-eureka=false",
                "eureka.client.fetch-registry=false"
        }
)
class SecurityConfigTest {

    @LocalServerPort
    private int port;

    @Autowired
    private TimeLimiterRegistry timeLimiterRegistry;

    @Autowired
    private ReactiveResilience4JCircuitBreakerFactory circuitBreakerFactory;

    private final HttpClient client = HttpClient.newHttpClient();

    private HttpResponse<String> get(String path, String basicAuth) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + path))
                .GET();
        if (basicAuth != null) {
            String encoded = Base64.getEncoder().encodeToString(basicAuth.getBytes(StandardCharsets.UTF_8));
            builder.header("Authorization", "Basic " + encoded);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void dashboardRootAndIndexHtmlArePermittedWithoutLogin() throws Exception {
        assertEquals(200, get("/", null).statusCode());
        assertEquals(200, get("/index.html", null).statusCode());
    }

    @Test
    void protectedRoutesReturn401WithoutLogin() throws Exception {
        assertEquals(401, get("/residents", null).statusCode());
        assertEquals(401, get("/visitors/passes", null).statusCode());
        assertEquals(401, get("/security/logs", null).statusCode());
    }

    @Test
    void protectedRouteReturns401WithWrongPassword() throws Exception {
        assertEquals(401, get("/residents", "guard:wrongpass").statusCode());
    }

    @Test
    void protectedRoutesReturnFriendly503FallbackWhenDownstreamServicesAreUnavailable() throws Exception {
        HttpResponse<String> res = get("/residents", "guard:guard123");
        assertEquals(503, res.statusCode());
        assertTrue(res.body().contains("resident-service is temporarily unavailable, other services are still running"));

        HttpResponse<String> vis = get("/visitors/passes", "guard:guard123");
        assertEquals(503, vis.statusCode());
        assertTrue(vis.body().contains("visitor-pass-service is temporarily unavailable, other services are still running"));

        HttpResponse<String> sec = get("/security/logs", "guard:guard123");
        assertEquals(503, sec.statusCode());
        assertTrue(sec.body().contains("security-alert-service is temporarily unavailable, other services are still running"));
    }

    @Test
    void circuitBreakerTimeLimiterDefaultsToFiveSeconds() {
        circuitBreakerFactory.create("visitor-pass-service-cb");
        assertEquals(
                Duration.ofSeconds(5),
                timeLimiterRegistry.timeLimiter("visitor-pass-service-cb").getTimeLimiterConfig().getTimeoutDuration()
        );
    }
}

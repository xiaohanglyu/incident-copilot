package dev.xiaohanglyu.incidentcopilot.common.health;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation;
import org.junit.jupiter.api.Order;
import dev.xiaohanglyu.incidentcopilot.support.PostgresImages;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Checks the health endpoint against a running PostgreSQL and then against one that has
 * gone away.
 *
 * <p>The tests are ordered because the last one stops the container: the context it
 * leaves behind can no longer reach a database, which is why it is also discarded
 * afterwards rather than reused by another test class.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Testcontainers
@TestMethodOrder(OrderAnnotation.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class HealthEndpointIT {

    @Container
    @ServiceConnection
    static final PostgreSQLContainer postgres = PostgresImages.current();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    private int port;

    @Test
    @Order(1)
    void reportsHealthyWhilePostgresIsReachable() throws Exception {
        HttpResponse<String> response = getHealth();

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @Order(2)
    void reportsOnPostgresAsPartOfHealth() throws Exception {
        // show-details is on in the test profile, so the database component is visible.
        assertThat(getHealth().body()).contains("\"db\"");
    }

    @Test
    @Order(3)
    void returnsARequestIdForHealthChecksToo() throws Exception {
        assertThat(getHealth().headers().firstValue(RequestId.HEADER)).isPresent();
    }

    @Test
    @Order(4)
    void reportsUnhealthyOncePostgresBecomesUnreachable() {
        postgres.stop();

        // The pool may hand out a connection it has not revalidated yet, so give the
        // endpoint a few polls to notice.
        await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofSeconds(1)).untilAsserted(() -> {
            HttpResponse<String> response = getHealth();
            assertThat(response.statusCode()).isEqualTo(503);
            assertThat(response.body()).contains("\"status\":\"DOWN\"");
        });
    }

    private HttpResponse<String> getHealth() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port + "/actuator/health"))
                .timeout(Duration.ofSeconds(20))
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}

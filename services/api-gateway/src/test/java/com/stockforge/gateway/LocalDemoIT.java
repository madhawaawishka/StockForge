package com.stockforge.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.client.RestTestClient;

/**
 * The demo page and cross-origin access as docker-compose.yml and the local profile switch them on. The opposite, the
 * secure default, is covered by {@link GatewayApiIT}. No request here reaches Redis or a downstream service.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"gateway.demo-page-enabled=true", "gateway.cors-allowed-origins=http://localhost:[*]"})
@AutoConfigureRestTestClient
class LocalDemoIT {

    @Autowired
    private RestTestClient client;

    @Test
    void theDemoPageIsServedAtTheRoot() {
        String page = client.get()
                .uri("/")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();
        assertThat(page).contains("<title>StockForge");
    }

    @Test
    void aConfiguredOriginMayCallTheApi() {
        client.options()
                .uri("/api/v1/reservations")
                .header(HttpHeaders.ORIGIN, "http://localhost:5500")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Idempotency-Key")
                .exchange()
                .expectStatus()
                .isOk()
                .expectHeader()
                .valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5500");
    }

    @Test
    void anyOtherOriginIsStillRefused() {
        client.options()
                .uri("/api/v1/reservations")
                .header(HttpHeaders.ORIGIN, "https://evil.example")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange()
                .expectStatus()
                .isForbidden()
                .expectHeader()
                .doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN);
    }
}

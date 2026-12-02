package com.busanfit.global.external;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.busanfit.global.external.tmap.TmapApiException;
import com.busanfit.global.external.tmap.TmapClient;
import com.busanfit.global.external.tmap.TmapProperties;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

class PooledHttpRequestFactoryTest {
    private static final int CONCURRENT = 20;
    private HttpServer server;
    private final Set<Integer> clientPorts = ConcurrentHashMap.newKeySet();
    private volatile long delayMillis = 100;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            clientPorts.add(exchange.getRemoteAddress().getPort());
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void concurrentBatchesReuseConnectionsInsteadOfOpeningNewOnes() throws Exception {
        int connections = connectionsForTwoConcurrentBatches(PooledHttpRequestFactory.create(Duration.ofSeconds(5)));
        // 두 번째 묶음은 첫 묶음의 연결을 다시 쓴다.
        assertThat(connections).isLessThanOrEqualTo(CONCURRENT);
    }

    @Test
    void previousFactoryOpenedNewConnectionsBeyondItsKeepAliveCache() throws Exception {
        // 회귀 근거: 이전 팩토리는 유휴 연결을 호스트당 5개만 보관해 두 번째 묶음에서 새 연결을 다시 만든다.
        var previous = new SimpleClientHttpRequestFactory();
        previous.setConnectTimeout(Duration.ofSeconds(5));
        previous.setReadTimeout(Duration.ofSeconds(5));
        assertThat(connectionsForTwoConcurrentBatches(previous)).isGreaterThan(CONCURRENT);
    }

    @Test
    void readTimeoutIsReportedAsTimeoutThroughTmapClient() {
        delayMillis = 2_000;
        var properties = new TmapProperties("test-key", baseUrl(), "/routes", Duration.ofMillis(300));
        var client = new TmapClient(RestClient.builder().baseUrl(baseUrl())
                .requestFactory(PooledHttpRequestFactory.create(properties.timeout())).build(), properties);
        assertThatThrownBy(() -> client.getCarRoute(35.1, 129.0, 35.2, 129.1))
                .isInstanceOf(TmapApiException.class).hasMessageContaining("시간이 초과");
    }

    private int connectionsForTwoConcurrentBatches(ClientHttpRequestFactory factory)
            throws InterruptedException, ExecutionException {
        var client = RestClient.builder().baseUrl(baseUrl()).requestFactory(factory).build();
        for (int batch = 0; batch < 2; batch++) {
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                var requests = IntStream.range(0, CONCURRENT)
                        .mapToObj(i -> executor.submit(() -> client.get().uri("/ping").retrieve().body(String.class)))
                        .toList();
                for (var request : requests) {
                    assertThat(request.get()).isEqualTo("{}");
                }
            }
        }
        return clientPorts.size();
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}

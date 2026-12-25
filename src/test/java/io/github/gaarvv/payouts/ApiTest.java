package io.github.gaarvv.payouts;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.client.RestClient;
import org.testcontainers.postgresql.PostgreSQLContainer;

/** Starts the real app against a real PostgreSQL. The background worker is off, so tests decide when it runs. */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"payouts.worker.enabled=false", "payouts.worker.max-attempts=3"})
abstract class ApiTest {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start(); // one container for all test classes; Testcontainers removes it at the end
    }

    @LocalServerPort
    int port;

    @Autowired
    JdbcClient jdbc;

    RestClient http;

    @BeforeEach
    void cleanStart() {
        jdbc.sql("TRUNCATE accounts, deposits, payouts, ledger_entries").update();
        http = RestClient.builder()
                .baseUrl("http://localhost:" + port)
                .defaultStatusHandler(status -> true, (request, response) -> { }) // let tests check error statuses
                .build();
    }

    @SuppressWarnings("rawtypes")
    ResponseEntity<Map> post(String path, String idempotencyKey, Object body) {
        return http.post().uri(path)
                .headers(h -> { if (idempotencyKey != null) h.set("Idempotency-Key", idempotencyKey); })
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve().toEntity(Map.class);
    }

    @SuppressWarnings("rawtypes")
    ResponseEntity<Map> get(String path) {
        return http.get().uri(path).retrieve().toEntity(Map.class);
    }

    String accountWith(long paise) {
        String id = (String) post("/accounts", null, Map.of("ownerName", "Asha")).getBody().get("id");
        if (paise > 0) {
            post("/accounts/" + id + "/deposits", UUID.randomUUID().toString(), Map.of("amountPaise", paise));
        }
        return id;
    }

    @SuppressWarnings("rawtypes")
    ResponseEntity<Map> requestPayout(String account, String key, long paise, String destination) {
        return post("/accounts/" + account + "/payouts", key, Map.of("amountPaise", paise, "destination", destination));
    }

    long balance(String account) {
        return ((Number) get("/accounts/" + account).getBody().get("balancePaise")).longValue();
    }

    String status(Object payoutId) {
        return (String) get("/payouts/" + payoutId).getBody().get("status");
    }

    long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    /** Runs the same task on many threads, released at the same moment. */
    static <T> List<T> allAtOnce(int threads, Callable<T> task) throws Exception {
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(threads)) {
            List<Future<T>> futures = IntStream.range(0, threads)
                    .mapToObj(i -> pool.submit(() -> { go.await(); return task.call(); })).toList();
            go.countDown();
            List<T> results = new java.util.ArrayList<>();
            for (Future<T> f : futures) results.add(f.get());
            return results;
        }
    }
}

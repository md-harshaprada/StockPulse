package com.stockpulse;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@SpringBootTest(properties = {
        "STOCKPULSE_OWNER_PASSWORD=owner-test-fixture",
        "STOCKPULSE_STAFF_PASSWORD=staff-test-fixture"
})
@AutoConfigureMockMvc
class InventoryPostgresTest {
    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String url = System.getenv("STOCKPULSE_TEST_DB_URL");
        if (url != null && !url.isBlank()) {
            registry.add("spring.datasource.url", () -> url);
            registry.add("spring.datasource.username", () -> System.getenv("STOCKPULSE_TEST_DB_USER"));
            registry.add("spring.datasource.password", () -> System.getenv("STOCKPULSE_TEST_DB_PASSWORD"));
            return;
        }
        var database = new PostgreSQLContainer<>("postgres:16");
        database.start();
        registry.add("spring.datasource.url", database::getJdbcUrl);
        registry.add("spring.datasource.username", database::getUsername);
        registry.add("spring.datasource.password", database::getPassword);
    }

    @Autowired Inventory inventory;
    @Autowired JdbcClient sql;
    @Autowired MockMvc http;

    @Test
    void credentialsAndOwnerPermissionsAreEnforced() throws Exception {
        String staff = basic("staff", "staff-test-fixture");
        String owner = basic("owner", "owner-test-fixture");
        http.perform(get("/api/dashboard")).andExpect(status().isUnauthorized());
        http.perform(get("/api/me").header("Authorization", staff))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ROLE_STAFF"));
        http.perform(get("/api/waste").header("Authorization", staff)).andExpect(status().isForbidden());
        http.perform(get("/api/waste").header("Authorization", owner)).andExpect(status().isOk());
        http.perform(get("/api/dashboard").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalProducts").isNumber());
        String product = """
                {"name":"Milk API","category":"Dairy","lowStockThreshold":5,"unitCost":20}
                """;
        http.perform(post("/api/products").header("Authorization", owner)
                .contentType("application/json").content(product)).andExpect(status().isForbidden());
        http.perform(post("/api/products").header("Authorization", staff)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json").content(product))
                .andExpect(status().isForbidden());
        http.perform(post("/api/products").header("Authorization", owner)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json").content(product))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.id").isNumber());
    }

    private static String basic(String username, String password) {
        return "Basic " + Base64.getEncoder().encodeToString(
                (username + ":" + password).getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void concurrentSalesCannotOversell() throws Exception {
        long batch = receive("concurrent", 5, 50);
        Callable<Boolean> sell = () -> {
            try {
                inventory.move(batch, Inventory.Kind.SALE, 30, "staff");
                return true;
            } catch (ResponseStatusException exception) {
                assertThat(exception.getStatusCode().value()).isEqualTo(409);
                return false;
            }
        };
        assertThat(race(sell)).containsExactlyInAnyOrder(true, false);
        assertThat(quantity(batch)).isEqualTo(20);
    }

    @Test
    void exactStockCanBeSoldAndConcurrentCancellationRestoresItOnce() throws Exception {
        long batch = receive("cancel", 5, 50);
        long sale = inventory.move(batch, Inventory.Kind.SALE, 50, "staff");
        assertThat(quantity(batch)).isZero();
        assertThatThrownBy(() -> inventory.move(batch, Inventory.Kind.SALE, 1, "staff"))
                .isInstanceOf(ResponseStatusException.class);
        var results = race(() -> inventory.cancel(sale, "staff"));
        assertThat(results.get(0)).isEqualTo(results.get(1));
        assertThat(inventory.cancel(sale, "staff")).isEqualTo(results.get(0));
        assertThat(quantity(batch)).isEqualTo(50);
    }

    @Test
    void windowsIncludeTodayAndTheirEndDate() {
        long today = receive("today", 0, 2);
        long seven = receive("seven", 7, 2);
        long eight = receive("eight", 8, 2);
        long fourteen = receive("fourteen", 14, 2);
        long thirty = receive("thirty", 30, 2);
        long expired = receive("expired", 0, 2);
        sql.sql("UPDATE batch SET expiry=? WHERE id=?").params(inventory.today().minusDays(1), expired).update();
        assertThat(inventory.expiring(7)).extracting(row -> row.get("id"))
                .contains(today, seven).doesNotContain(eight, expired);
        assertThat(inventory.expiring(14)).extracting(row -> row.get("id"))
                .contains(eight, fourteen).doesNotContain(thirty);
        assertThat(inventory.expiring(30)).extracting(row -> row.get("id")).contains(thirty);
        assertThatThrownBy(() -> inventory.move(expired, Inventory.Kind.SALE, 1, "staff"))
                .isInstanceOf(ResponseStatusException.class);
        inventory.move(expired, Inventory.Kind.EXPIRY_WRITE_OFF, 1, "staff");
        assertThat(quantity(expired)).isEqualTo(1);
    }

    private long receive(String code, int days, int quantity) {
        long product = inventory.createProduct("Milk " + code, "Dairy", 5, BigDecimal.valueOf(20));
        return inventory.receive(product, code, inventory.today().plusDays(days), quantity, "owner");
    }

    private int quantity(long id) {
        return sql.sql("SELECT quantity FROM batch WHERE id=?").param(id).query(Integer.class).single();
    }

    private static <T> List<T> race(Callable<T> operation) throws Exception {
        var start = new CountDownLatch(1);
        var executor = Executors.newFixedThreadPool(2);
        Callable<T> task = () -> {
            start.await();
            return operation.call();
        };
        try {
            var first = executor.submit(task);
            var second = executor.submit(task);
            start.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }
}

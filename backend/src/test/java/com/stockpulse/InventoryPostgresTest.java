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
import org.springframework.mock.web.MockHttpSession;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

@SpringBootTest(properties = {
        "STOCKPULSE_OWNER_PASSWORD=owner-test-fixture",
        "STOCKPULSE_STAFF_PASSWORD=staff-test-fixture",
        "STOCKPULSE_OWNER_SIGNUP_CODE=test-only-owner-signup-code-000001"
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

    @Test
    void ownersCreateStaffWithRequiredDetailsAndStaffCannotChangeTheirProfile() throws Exception {
        String password = "signup-test-password";
        String owner = basic("owner", "owner-test-fixture");
        String staff = basic("staff", "staff-test-fixture");
        String details = """
                {"username":"worker","password":"signup-test-password","fullName":"Example Staff",
                 "phone":"+1 555 0100","designation":"Stock associate"}
                """;
        http.perform(accountPost("/api/accounts/STAFF", details)).andExpect(status().isUnauthorized());
        http.perform(accountPost("/api/accounts/staff", details)).andExpect(status().isUnauthorized());
        http.perform(accountPost("/api/accounts/staff", details).header("Authorization", staff))
                .andExpect(status().isForbidden());
        http.perform(accountPost("/api/accounts/staff", details.replace("Stock associate", ""))
                .header("Authorization", owner)).andExpect(status().isBadRequest());
        http.perform(accountPost("/api/accounts/staff", details).header("Authorization", owner))
                .andExpect(status().isCreated());
        http.perform(accountPost("/api/accounts/staff", details.replace("worker", "Worker"))
                .header("Authorization", owner)).andExpect(status().isConflict());
        String worker = basic("worker", password);
        http.perform(get("/api/me").header("Authorization", worker))
                .andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ROLE_STAFF"))
                .andExpect(jsonPath("$.passwordChangeRequired").value(true));
        http.perform(get("/api/dashboard").header("Authorization", worker)).andExpect(status().isForbidden());
        var firstSession = http.perform(post("/api/session").header("Authorization", worker)
                .header("X-StockPulse-Client", "StockPulse")).andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) firstSession.getRequest().getSession(false);
        assertThat(session).isNotNull();
        http.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.passwordChangeRequired").value(true));
        http.perform(put("/api/accounts/password").session(session)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json")
                .content("""
                        {"currentPassword":"wrong-test-password","newPassword":"new-staff-test-password"}
                        """)).andExpect(status().isBadRequest());
        http.perform(put("/api/accounts/password").session(session)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json")
                .content("""
                        {"currentPassword":"signup-test-password","newPassword":"new-staff-test-password"}
                        """)).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        http.perform(get("/api/me").header("Authorization", worker)).andExpect(status().isUnauthorized());
        worker = basic("worker", "new-staff-test-password");
        String revision = """
                {"fullName":"Revised Name","phone":"+1 555 0101","designation":"Store manager"}
                """;
        http.perform(put("/api/accounts/profile").header("Authorization", worker)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json").content(revision))
                .andExpect(status().isForbidden());
        http.perform(get("/api/accounts/profile").header("Authorization", worker))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Example Staff"))
                .andExpect(jsonPath("$.designation").value("Stock associate"))
                .andExpect(jsonPath("$.phone").value("+1 555 0100"))
                .andExpect(jsonPath("$.address").doesNotExist());
        http.perform(get("/api/accounts/staff").header("Authorization", worker)).andExpect(status().isForbidden());
        http.perform(get("/api/accounts/staff").header("Authorization", owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == 'worker')].profile.phone",
                        org.hamcrest.Matchers.contains("+1 555 0100")));
        assertThat(sql.sql("SELECT password_hash FROM account WHERE username='worker'")
                .query(String.class).single()).startsWith("$2a$").isNotEqualTo(password);
    }

    @Test
    void ownerSignupRequiresCodeAndDetailsAndOwnerCanUpdateTheirOwnProfile() throws Exception {
        String signup = """
                {"code":"%s","account":{"username":"supervisor","password":"signup-test-password",
                  "fullName":"Example Owner","phone":"+1 555 0102","designation":"Store owner"}}
                """;
        http.perform(accountPost("/api/accounts/OWNER", signup.formatted("wrong-code")))
                .andExpect(status().isForbidden());
        http.perform(accountPost("/api/accounts/OWNER", signup.formatted("test-only-owner-signup-code-000001")))
                .andExpect(status().isCreated());
        String owner = basic("supervisor", "signup-test-password");
        http.perform(get("/api/accounts/profile").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Example Owner"));
        http.perform(put("/api/accounts/profile").header("Authorization", owner)
                .header("X-StockPulse-Client", "StockPulse").contentType("application/json")
                .content("""
                        {"fullName":"Updated Owner","phone":"+1 555 0103","designation":"Proprietor"}
                        """)).andExpect(status().isNoContent());
        http.perform(get("/api/accounts/profile").header("Authorization", owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Updated Owner"));
    }

    @Test
    void sessionSurvivesRequestsUntilLogout() throws Exception {
        var result = http.perform(post("/api/session")
                .header("Authorization", basic("owner", "owner-test-fixture"))
                .header("X-StockPulse-Client", "StockPulse")).andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        assertThat(session).isNotNull();
        http.perform(get("/api/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("owner"));
        http.perform(get("/api/dashboard").session(session)).andExpect(status().isOk());
        http.perform(post("/api/session/logout").session(session)
                .header("X-StockPulse-Client", "StockPulse")).andExpect(status().isNoContent());
        assertThat(session.isInvalid()).isTrue();
        http.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder accountPost(
            String path, String json) {
        return post(path).header("X-StockPulse-Client", "StockPulse")
                .contentType("application/json").content(json);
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

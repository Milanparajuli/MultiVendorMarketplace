package com.multivendor.marketplace.tenant;

import com.multivendor.marketplace.shared.kernel.security.PqcBox;
import com.multivendor.marketplace.shared.kernel.security.Role;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.security.KeyPair;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each marketplace's database and its one login (target-architecture.md section 6). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TenantTestSupport.class)
class MarketplaceDatabaseIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JsonMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PostgreSQLContainer postgres;

    final String superAdmin = TenantTestSupport.userToken(UUID.randomUUID(), Role.SUPER_ADMIN);
    final String catalogService = TenantTestSupport.serviceToken("catalog-service", "internal tenant.provisioning");

    @Test
    void eachMarketplaceGetsItsOwnDatabaseOwnedByItsOwnLoginWhichReachesNothingElse() throws Exception {
        String a = "shop-" + suffix();
        String b = "shop-" + suffix();
        UUID idA = create(a, a.replace('-', '_') + "_db");
        UUID idB = create(b, b.replace('-', '_') + "_db");
        String dbA = "mvm_t_" + a.replace('-', '_');

        // The database is named after the slug, owned by the marketplace's login, and closed to everyone else.
        assertThat(jdbc.sql("select pg_get_userbyid(datdba) from pg_database where datname = :d").param("d", dbA).query(String.class).single())
                .isEqualTo(a.replace('-', '_') + "_db");
        assertThat(jdbc.sql("select rolsuper or rolcreatedb or rolcreaterole from pg_roles where rolname = :r")
                .param("r", a.replace('-', '_') + "_db").query(Boolean.class).single()).isFalse();
        // Its limits: sessions at once, and statement and idle timeouts (requests only; migrations switch them off).
        assertThat(jdbc.sql("select rolconnlimit from pg_roles where rolname = :r").param("r", a.replace('-', '_') + "_db")
                .query(Integer.class).single()).isEqualTo(30);
        assertThat(jdbc.sql("select array_to_string(rolconfig, ',') from pg_roles where rolname = :r").param("r", a.replace('-', '_') + "_db")
                .query(String.class).single())
                .contains("statement_timeout=30s", "idle_in_transaction_session_timeout=30s", "idle_session_timeout=15min");
        // The console shows it, without any password.
        mvc.perform(withToken(get("/api/v1/platform/tenants/" + idA), superAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.database.database").value(dbA))
                .andExpect(jsonPath("$.data.database.username").value(a.replace('-', '_') + "_db"))
                .andExpect(jsonPath("$.data.database.platformServer").value(true))
                .andExpect(jsonPath("$.data.database.passwordVersion").value(1));
        assertThat(body(mvc.perform(withToken(get("/api/v1/platform/tenants/" + idA), superAdmin))).toString()).doesNotContainIgnoringCase("password\":\"");
        // At rest the password is sealed, never stored readable.
        assertThat(jdbc.sql("select password_sealed from tenant_database_routes where tenant_id = :id").param("id", idA).query(String.class).single())
                .hasSizeGreaterThan(1500);

        // A service gets the route with the password sealed to its own key; it opens it and signs in.
        Route routeA = route(idA);
        Route routeB = route(idB);
        try (Connection c = DriverManager.getConnection(routeA.url(), routeA.username(), routeA.password()); Statement st = c.createStatement()) {
            st.execute("create schema catalog_service");
            st.execute("create table catalog_service.products (id int primary key)");
            st.execute("insert into catalog_service.products values (1)");
            st.execute("create schema order_service");   // every service's schema: the login owns the whole database
        }
        // It cannot open another marketplace's database, the platform database ("test" here) or "postgres".
        assertRefused(server() + "mvm_t_" + b.replace('-', '_'), routeA);
        assertRefused(server() + "test", routeA);
        assertRefused(server() + "postgres", routeA);
        assertRefused(routeA.url(), routeB);
        // The root login reaches every marketplace database.
        try (Connection c = DriverManager.getConnection(routeA.url(), "mvm_admin", "test-root-password-0123"); Statement st = c.createStatement();
             var rs = st.executeQuery("select count(*) from catalog_service.products")) {
            assertThat(rs.next() && rs.getInt(1) == 1).isTrue();
        }
    }

    @Test
    void aChangedPasswordWorksForNewConnectionsAndOpenOnesKeepWorking() throws Exception {
        String slug = "rot-" + suffix();
        UUID id = create(slug, slug.replace('-', '_') + "_db");
        Route before = route(id);
        try (Connection open = DriverManager.getConnection(before.url(), before.username(), before.password())) {
            mvc.perform(withToken(post("/api/v1/platform/tenants/" + id + "/database/password"), superAdmin))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.passwordVersion").value(2));

            Route after = route(id);
            assertThat(after.version()).isEqualTo(2);
            assertThat(after.password()).isNotEqualTo(before.password());
            try (Statement st = open.createStatement(); var rs = st.executeQuery("select 1")) {
                assertThat(rs.next()).isTrue();      // the connection opened before the change still works
            }
            DriverManager.getConnection(after.url(), after.username(), after.password()).close();
            assertThatThrownBy(() -> DriverManager.getConnection(before.url(), before.username(), before.password()))
                    .isInstanceOf(SQLException.class).extracting(ex -> ((SQLException) ex).getSQLState()).isEqualTo("28P01");
        }
        // Every service is told (outbox), so it fetches the new password at once.
        assertThat(jdbc.sql("select count(*) from outbox_events where event_type = 'tenant.database-password-changed' and aggregate_id = :id")
                .param("id", id.toString()).query(Long.class).single()).isEqualTo(1);
    }

    @Test
    void theFormIsCheckedBeforeAnythingIsCreated() throws Exception {
        String slug = "chk-" + suffix();
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", "mvm_sneaky"))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DATABASE_USERNAME_INVALID"));
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", "mvm_admin"))))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of())))
                .andExpect(status().isBadRequest());
        create("tkn-" + suffix(), "taken_login");
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", "taken_login"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("DATABASE_USERNAME_TAKEN"));
        // Another server: its admin login is tried before saving.
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", "other_db", "platformServer", false,
                        "jdbcUrl", server(), "adminUsername", "mvm_admin", "adminPassword", "wrong-password"))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DATABASE_SERVER_UNREACHABLE"));
        mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", "other_db", "platformServer", false,
                        "jdbcUrl", "not-a-url", "adminUsername", "x", "adminPassword", "y"))))
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("DATABASE_SERVER_INVALID"));
        // Nothing was saved for the slug.
        assertThat(jdbc.sql("select count(*) from tenants where slug = :s").param("s", slug).query(Long.class).single()).isZero();
    }

    @Test
    void anotherServerIsUsedWithItsOwnAdminLogin() throws Exception {
        String slug = "ext-" + suffix();
        UUID id = UUID.fromString(body(mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of(
                "username", slug.replace('-', '_') + "_db", "platformServer", false, "jdbcUrl", postgres.getJdbcUrl(),
                "adminUsername", "mvm_admin", "adminPassword", "test-root-password-0123"))))
                .andExpect(status().isCreated())).path("data").path("id").asString());
        Route route = route(id);
        DriverManager.getConnection(route.url(), route.username(), route.password()).close();
        assertThat(jdbc.sql("select platform_server from tenant_database_routes where tenant_id = :id").param("id", id).query(Boolean.class).single())
                .isFalse();
    }

    @Test
    void onlyServicesThatHoldMarketplaceDataGetTheRoute() throws Exception {
        String slug = "svc-" + suffix();
        UUID id = create(slug, slug.replace('-', '_') + "_db");
        Map<String, String> request = Map.of("publicKey", PqcBox.encodePublicKey(PqcBox.generateKeyPair().getPublic()));
        mvc.perform(withToken(post("/internal/v1/tenants/" + id + "/database"),
                        TenantTestSupport.serviceToken("scheduler-service", "internal tenant.provisioning"), request))
                .andExpect(status().isForbidden());
        mvc.perform(withToken(post("/internal/v1/tenants/" + id + "/database"),
                        TenantTestSupport.serviceToken("catalog-service", "internal tenant.read"), request))
                .andExpect(status().isForbidden());
        mvc.perform(withToken(post("/internal/v1/tenants/" + UUID.randomUUID() + "/database"), catalogService, request))
                .andExpect(status().isNotFound());
    }

    private UUID create(String slug, String username) throws Exception {
        return UUID.fromString(body(mvc.perform(withToken(post("/api/v1/platform/tenants"), superAdmin, body(slug, Map.of("username", username))))
                .andExpect(status().isCreated())).path("data").path("id").asString());
    }

    private Route route(UUID id) throws Exception {
        KeyPair mine = PqcBox.generateKeyPair();
        JsonNode data = body(mvc.perform(withToken(post("/internal/v1/tenants/" + id + "/database"), catalogService,
                        Map.of("publicKey", PqcBox.encodePublicKey(mine.getPublic()))))
                .andExpect(status().isOk())).path("data");
        String password = PqcBox.open(mine.getPrivate(), data.path("sealedPassword").asString(), "db-password:" + id);
        return new Route(data.path("jdbcUrl").asString(), data.path("username").asString(), password, data.path("version").asInt());
    }

    private void assertRefused(String url, Route login) {
        assertThatThrownBy(() -> DriverManager.getConnection(url, login.username(), login.password()).close())
                .isInstanceOf(SQLException.class);
    }

    /** jdbc:postgresql://host:port/ of the test container. */
    private String server() {
        return postgres.getJdbcUrl().replaceFirst("/test(\\?.*)?$", "/");
    }

    private Map<String, Object> body(String slug, Map<String, Object> database) {
        Map<String, Object> body = new HashMap<>(Map.of("slug", slug, "planCode", "STARTER",
                "profile", Map.of("name", "Shop", "legalName", "Shop Pvt Ltd", "contactEmail", "owner@shop.example", "contactPhone", "+9779812345678"),
                "admin", Map.of("email", "admin@shop.example", "fullName", "Sita Admin", "phone", "+9779812345678", "password", "Str0ngPassw0rd")));
        if (!database.isEmpty()) {
            body.put("database", database);
        }
        return body;
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token) {
        return withToken(request, token, null);
    }

    private MockHttpServletRequestBuilder withToken(MockHttpServletRequestBuilder request, String token, Object body) {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return request;
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private static String suffix() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private record Route(String url, String username, String password, int version) {
    }
}

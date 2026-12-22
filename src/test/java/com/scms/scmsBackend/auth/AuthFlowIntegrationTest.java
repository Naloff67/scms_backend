package com.scms.scmsBackend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * Runs the login flow end to end against a real PostgreSQL and a real Keycloak (started with the same realm
 * file as docker-compose). Needs Docker.
 */
@SpringBootTest
class AuthFlowIntegrationTest {

	private static final String TENANT = "11111111-1111-4111-8111-111111111111";
	private static final String OTHER_TENANT = "99999999-9999-4999-8999-999999999999";
	private static final String EMAIL = "resident@demo.scms.local";
	private static final String PASSWORD = "Resident@123";

	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16");

	static final GenericContainer<?> KEYCLOAK = new GenericContainer<>("quay.io/keycloak/keycloak:26.4")
		.withCommand("start-dev", "--import-realm")
		.withCopyFileToContainer(MountableFile.forHostPath("infra/keycloak/scms-realm.json"),
				"/opt/keycloak/data/import/scms-realm.json")
		.withExposedPorts(8080)
		.waitingFor(Wait.forHttp("/realms/scms").forPort(8080).withStartupTimeout(java.time.Duration.ofMinutes(3)));

	static {
		POSTGRES.start();
		KEYCLOAK.start();
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("SCMS_DB_URL", POSTGRES::getJdbcUrl);
		registry.add("SCMS_DB_USER", POSTGRES::getUsername);
		registry.add("SCMS_DB_PASSWORD", POSTGRES::getPassword);
		registry.add("KEYCLOAK_URL", () -> "http://" + KEYCLOAK.getHost() + ":" + KEYCLOAK.getMappedPort(8080));
		registry.add("KEYCLOAK_CLIENT_SECRET", () -> "local-dev-secret");
		registry.add("spring.flyway.locations", () -> "classpath:db/migration,classpath:db/dev");
	}

	@Autowired
	WebApplicationContext context;

	@Autowired
	JdbcTemplate jdbc;

	MockMvc mvc;

	@BeforeEach
	void setUp() {
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		jdbc.update("update users set failed_login_count = 0, locked_until = null, status = 'active'");
	}

	@Test
	void loginWithEmailReturnsTokensAndProfile() throws Exception {
		String body = login(TENANT, "{\"email\":\"%s\",\"password\":\"%s\",\"platform\":\"mobile_android\"}".formatted(EMAIL, PASSWORD))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.token_type").value("Bearer"))
			.andExpect(jsonPath("$.expires_in").value(900))
			.andExpect(jsonPath("$.refresh_token").isNotEmpty())
			.andExpect(jsonPath("$.user.email").value(EMAIL))
			.andExpect(jsonPath("$.user.full_name").value("Demo Resident"))
			.andExpect(jsonPath("$.user.role").value("resident"))
			.andExpect(jsonPath("$.user.status").value("active"))
			.andExpect(jsonPath("$.user.email_verified").value(true))
			.andExpect(jsonPath("$.user.last_login_at").isNotEmpty())
			.andExpect(jsonPath("$.user.units[0].unit_number").value("A-12-03"))
			.andExpect(jsonPath("$.user.units[0].resident_type").value("owner"))
			.andExpect(jsonPath("$.user.units[0].is_primary").value(true))
			.andReturn().getResponse().getContentAsString();

		String accessToken = JsonPath.read(body, "$.access_token");
		mvc.perform(get("/users/me").header("Authorization", "Bearer " + accessToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.email").value(EMAIL))
			.andExpect(jsonPath("$.units[0].block").value("A"));

		assertThat(jdbc.queryForObject("select keycloak_id is not null and last_login_device = 'mobile_android' from users where email = ?",
				Boolean.class, EMAIL)).isTrue();
	}

	@Test
	void loginWithPhoneInAnyMalaysianFormat() throws Exception {
		for (String phone : new String[] { "0123456789", "012-3456789", "+60123456789" }) {
			login(TENANT, "{\"phone\":\"%s\",\"password\":\"%s\"}".formatted(phone, PASSWORD))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.user.phone").value("0123456789"));
		}
	}

	@Test
	void rememberMeIssuesAWorkingRefreshToken() throws Exception {
		String body = login(TENANT, "{\"email\":\"%s\",\"password\":\"%s\",\"remember_me\":true}".formatted(EMAIL, PASSWORD))
			.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		refresh(JsonPath.read(body, "$.refresh_token")).andExpect(status().isOk());
	}

	@Test
	void wrongPasswordUnknownUserAndWrongTenantAllLookTheSame() throws Exception {
		String wrongPassword = "{\"email\":\"%s\",\"password\":\"Wrong@12345\"}".formatted(EMAIL);
		String unknownUser = "{\"email\":\"nobody@demo.scms.local\",\"password\":\"%s\"}".formatted(PASSWORD);
		String valid = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD);

		login(TENANT, wrongPassword).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		login(TENANT, unknownUser).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		login(OTHER_TENANT, valid).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
	}

	@Test
	void badRequests() throws Exception {
		String valid = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD);
		mvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(valid))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("X-Tenant-ID"));
		login(TENANT, "{\"password\":\"%s\"}".formatted(PASSWORD))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
			.andExpect(jsonPath("$.errors[0].field").value("email"));
		login(TENANT, "{\"email\":\"not-an-email\",\"password\":\"x\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("email"));
		login(TENANT, "{\"email\":\"%s\"}".formatted(EMAIL))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("password"));
		login(TENANT, "not json").andExpect(status().isBadRequest());

		// an empty form reports both fields at once, with the messages the app displays
		login(TENANT, "{\"phone\":\"\",\"password\":\"\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors.length()").value(2))
			.andExpect(jsonPath("$.errors[?(@.field == 'email')].message").value("Please enter your email address or phone number"))
			.andExpect(jsonPath("$.errors[?(@.field == 'password')].message").value("Please enter your password"));
		login(TENANT, "{\"phone\":\"12345\",\"password\":\"whatever1\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("phone"))
			.andExpect(jsonPath("$.errors[0].message").value("Please enter a valid phone number"));
	}

	@Test
	void accountLocksAfterFiveFailuresEvenForTheRightPassword() throws Exception {
		String wrong = "{\"email\":\"%s\",\"password\":\"Wrong@12345\"}".formatted(EMAIL);
		String valid = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD);
		for (int i = 0; i < 5; i++) {
			login(TENANT, wrong).andExpect(status().isUnauthorized());
		}
		login(TENANT, valid).andExpect(status().isLocked()).andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

		// once the lock has run out, the right password works and the counter starts again
		jdbc.update("update users set locked_until = now() - interval '1 minute'");
		login(TENANT, valid).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select failed_login_count from users where email = ?", Integer.class, EMAIL)).isZero();
	}

	@Test
	void fourFailuresThenSuccessDoesNotLock() throws Exception {
		String wrong = "{\"email\":\"%s\",\"password\":\"Wrong@12345\"}".formatted(EMAIL);
		for (int i = 0; i < 4; i++) {
			login(TENANT, wrong).andExpect(status().isUnauthorized());
		}
		login(TENANT, "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)).andExpect(status().isOk());
	}

	@Test
	void suspendedAndPendingAccountsCannotLogIn() throws Exception {
		String valid = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD);
		jdbc.update("update users set status = 'suspended'");
		login(TENANT, valid).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		jdbc.update("update users set status = 'pending'");
		login(TENANT, valid).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_PENDING"));
	}

	@Test
	void refreshThenLogoutKillsTheSession() throws Exception {
		String body = login(TENANT, "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD))
			.andReturn().getResponse().getContentAsString();

		String refreshed = refresh(JsonPath.read(body, "$.refresh_token"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.access_token").isNotEmpty())
			.andExpect(jsonPath("$.expires_in").value(900))
			.andExpect(jsonPath("$.user").doesNotExist())
			.andReturn().getResponse().getContentAsString();
		String accessToken = JsonPath.read(refreshed, "$.access_token");
		String refreshToken = JsonPath.read(refreshed, "$.refresh_token");

		mvc.perform(post("/auth/logout").header("Authorization", "Bearer " + accessToken))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.message").isNotEmpty());

		refresh(refreshToken).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
		refresh("garbage").andExpect(status().isUnauthorized());
	}

	@Test
	void protectedEndpointsRejectMissingBadAndCrossTenantTokens() throws Exception {
		mvc.perform(get("/users/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		mvc.perform(get("/users/me").header("Authorization", "Bearer not.a.token")).andExpect(status().isUnauthorized());
		mvc.perform(post("/auth/logout")).andExpect(status().isUnauthorized());

		String body = login(TENANT, "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD))
			.andReturn().getResponse().getContentAsString();
		String accessToken = JsonPath.read(body, "$.access_token");
		mvc.perform(get("/users/me").header("Authorization", "Bearer " + accessToken).header("X-Tenant-ID", TENANT))
			.andExpect(status().isOk());
		mvc.perform(get("/users/me").header("Authorization", "Bearer " + accessToken).header("X-Tenant-ID", OTHER_TENANT))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TENANT_MISMATCH"));
	}

	private ResultActions login(String tenant, String json) throws Exception {
		return mvc.perform(post("/auth/login").header("X-Tenant-ID", tenant).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions refresh(String refreshToken) throws Exception {
		return mvc.perform(post("/auth/refresh-token").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refresh_token\":\"" + refreshToken + "\"}"));
	}
}

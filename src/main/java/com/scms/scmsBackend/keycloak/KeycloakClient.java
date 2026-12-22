package com.scms.scmsBackend.keycloak;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * The only class that talks to Keycloak. User passwords pass through here to Keycloak's token endpoint and
 * are never stored or logged by this service.
 */
@Component
@EnableConfigurationProperties(KeycloakProperties.class)
public class KeycloakClient {

	private final KeycloakProperties properties;
	private final RestClient http;

	public KeycloakClient(KeycloakProperties properties) {
		this.properties = properties;
		JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
		factory.setReadTimeout(Duration.ofSeconds(10));
		this.http = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(factory).build();
	}

	/** Exchanges a username and password for tokens. {@code longLived} requests an offline (30-day) refresh token. */
	public KeycloakToken login(String username, String password, boolean longLived) {
		MultiValueMap<String, String> form = clientForm("password");
		form.add("username", username);
		form.add("password", password);
		form.add("scope", longLived ? "openid offline_access" : "openid");
		return requestToken(form);
	}

	public KeycloakToken refresh(String refreshToken) {
		MultiValueMap<String, String> form = clientForm("refresh_token");
		form.add("refresh_token", refreshToken);
		return requestToken(form);
	}

	/** Ends a Keycloak session (the {@code sid} claim), which invalidates its refresh token. */
	public void endSession(String sessionId) {
		String serviceToken = requestToken(clientForm("client_credentials")).accessToken();
		deleteSession(sessionId, serviceToken, false);
		deleteSession(sessionId, serviceToken, true);
	}

	private void deleteSession(String sessionId, String serviceToken, boolean offline) {
		try {
			http.delete()
				.uri(b -> b.path(properties.sessionPath()).queryParam("isOffline", offline).build(sessionId))
				.headers(h -> h.setBearerAuth(serviceToken))
				.retrieve()
				.toBodilessEntity();
		}
		catch (RestClientResponseException ex) {
			if (ex.getStatusCode() != HttpStatus.NOT_FOUND) {
				throw new KeycloakUnavailableException("Keycloak session delete failed: " + ex.getStatusCode(), ex);
			}
		}
		catch (RestClientException ex) {
			throw new KeycloakUnavailableException("Keycloak is unreachable", ex);
		}
	}

	private KeycloakToken requestToken(MultiValueMap<String, String> form) {
		try {
			KeycloakToken token = http.post()
				.uri(properties.tokenPath())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(KeycloakToken.class);
			if (token == null || token.accessToken() == null) {
				throw new KeycloakUnavailableException("Keycloak returned an empty token response", null);
			}
			return token;
		}
		catch (RestClientResponseException ex) {
			// invalid_grant (wrong password, disabled user, dead refresh token) comes back as 400 or 401
			if (ex.getStatusCode().is4xxClientError() && ex.getResponseBodyAsString().contains("invalid_grant")) {
				throw new KeycloakRejectedException("Keycloak rejected the grant");
			}
			throw new KeycloakUnavailableException("Keycloak token request failed: " + ex.getStatusCode(), ex);
		}
		catch (RestClientException ex) {
			throw new KeycloakUnavailableException("Keycloak is unreachable", ex);
		}
	}

	private MultiValueMap<String, String> clientForm(String grantType) {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", grantType);
		form.add("client_id", properties.clientId());
		form.add("client_secret", properties.clientSecret());
		return form;
	}
}

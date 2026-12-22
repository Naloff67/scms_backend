package com.scms.scmsBackend.keycloak;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("scms.keycloak")
public record KeycloakProperties(String baseUrl, String realm, String clientId, String clientSecret) {

	String tokenPath() {
		return "/realms/" + realm + "/protocol/openid-connect/token";
	}

	String sessionPath() {
		return "/admin/realms/" + realm + "/sessions/{sessionId}";
	}
}

package com.scms.scmsBackend.common.security;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * The tenant of an authenticated request is the {@code tenant_id} claim of its token. A token without that
 * claim is rejected, and so is a request whose {@code X-Tenant-ID} header names a different tenant.
 */
class TenantHeaderFilter extends OncePerRequestFilter {

	static final String TENANT_HEADER = "X-Tenant-ID";
	static final String TENANT_CLAIM = "tenant_id";

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication != null && authentication.getPrincipal() instanceof Jwt jwt) {
			String claim = jwt.getClaimAsString(TENANT_CLAIM);
			String header = request.getHeader(TENANT_HEADER);
			if (claim == null || (header != null && !header.equalsIgnoreCase(claim))) {
				SecurityConfig.writeError(response, HttpServletResponse.SC_FORBIDDEN, "TENANT_MISMATCH",
						"Token is not valid for this tenant");
				return;
			}
		}
		chain.doFilter(request, response);
	}
}

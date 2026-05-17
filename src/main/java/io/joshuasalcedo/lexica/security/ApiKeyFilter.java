package io.joshuasalcedo.lexica.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * Gates every HTTP and WebSocket-handshake request with the configured API key.
 * Accepts the key via:
 * <ul>
 *   <li>{@code X-API-Key: <key>} header</li>
 *   <li>{@code Authorization: Bearer <key>} header</li>
 *   <li>{@code ?apiKey=<key>} query parameter (useful for browser WebSocket clients
 *       which can't set custom headers)</li>
 * </ul>
 * <p>
 * Paths under {@code /v3/api-docs}, {@code /swagger-ui}, {@code /swagger-resources},
 * and {@code /webjars} are open so the OpenAPI UI works without the key. Tighten that
 * via {@code lexica.security.public-paths} if you want them protected too.
 */
@Component
public class ApiKeyFilter extends OncePerRequestFilter {

	private static final Set<String> DEFAULT_PUBLIC = Set.of(
			"/v3/api-docs",
			"/swagger-ui",
			"/swagger-resources",
			"/webjars",
			"/error");

	private final ApiKeyProvider provider;
	private final Set<String> publicPrefixes;

	public ApiKeyFilter(
			ApiKeyProvider provider,
			@Value("${lexica.security.public-paths:}") String extraPublic) {
		this.provider = provider;
		if (extraPublic == null || extraPublic.isBlank()) {
			this.publicPrefixes = DEFAULT_PUBLIC;
		} else {
			var set = new java.util.HashSet<>(DEFAULT_PUBLIC);
			for (String p : extraPublic.split(",")) if (!p.isBlank()) set.add(p.trim());
			this.publicPrefixes = Set.copyOf(set);
		}
	}

	@Override
	protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
			throws ServletException, IOException {
		String path = req.getRequestURI();
		for (String prefix : publicPrefixes) {
			if (path.startsWith(prefix)) { chain.doFilter(req, res); return; }
		}

		String key = req.getHeader("X-API-Key");
		if (key == null) {
			String auth = req.getHeader("Authorization");
			if (auth != null && auth.startsWith("Bearer ")) key = auth.substring(7);
		}
		if (key == null) key = req.getParameter("apiKey");

		if (provider.matches(key)) {
			chain.doFilter(req, res);
		} else {
			res.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			res.setContentType("application/json");
			res.getWriter().write("{\"error\":\"missing or invalid API key\"}");
		}
	}
}

package io.joshuasalcedo.textindex.apicall;

import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.http.HttpMethod;

import java.util.Map;

/**
 * Describes an outbound REST call. The server executes it server-side, then stores
 * the response body as a new Text with {@link io.joshuasalcedo.textindex.valueobject.SourceType#API}.
 */
@Schema(description = "Outbound REST call to execute. The response body becomes a stored text.")
public record ApiCallCommand(
		@Schema(description = "HTTP method", example = "GET", requiredMode = Schema.RequiredMode.REQUIRED)
		HttpMethod method,

		@Schema(description = "Absolute URL to call", example = "https://api.example.com/v1/items", requiredMode = Schema.RequiredMode.REQUIRED)
		String url,

		@Schema(description = "Request headers")
		Map<String, String> headers,

		@Schema(description = "Query string parameters")
		Map<String, String> queryParams,

		@Schema(description = "Request body, sent verbatim. Set Content-Type via headers.")
		String body) {

	public ApiCallCommand {
		if (method == null) throw new IllegalArgumentException("method is required");
		if (url == null || url.isBlank()) throw new IllegalArgumentException("url is required");
	}
}

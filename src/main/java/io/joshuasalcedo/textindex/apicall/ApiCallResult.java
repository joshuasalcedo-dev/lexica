package io.joshuasalcedo.textindex.apicall;

import io.joshuasalcedo.textindex.text.TextSummary;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Outcome of an outbound REST call.")
public record ApiCallResult(
		@Schema(description = "True when the upstream returned 2xx") boolean ok,
		@Schema(description = "Upstream HTTP status, or 0 if the call never completed") int status,
		@Schema(description = "Human-readable summary of what happened") String message,
		@Schema(description = "Persisted text built from the response body. Null only when no body was returned and the call failed before reaching the server.")
		TextSummary text) {

	public static ApiCallResult success(int status, TextSummary text) {
		return new ApiCallResult(true, status, "OK", text);
	}

	public static ApiCallResult failed(int status, String message, TextSummary text) {
		return new ApiCallResult(false, status, message, text);
	}
}

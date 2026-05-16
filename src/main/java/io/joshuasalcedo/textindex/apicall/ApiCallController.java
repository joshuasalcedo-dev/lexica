package io.joshuasalcedo.textindex.apicall;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api-calls")
@Tag(name = "API calls", description = "Trigger outbound REST calls; the response body is stored as a new text with source=API.")
public class ApiCallController {

	private final ApiCallService apiCallService;

	public ApiCallController(ApiCallService apiCallService) {
		this.apiCallService = apiCallService;
	}

	@Operation(
			summary = "Execute an outbound REST call",
			description = "Returns 200 with the saved text on 2xx. On non-2xx the response body is still saved and ok=false is returned. On transport failure no text is saved and the result describes the error.")
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<ApiCallResult> execute(@RequestBody ApiCallCommand command) {
		ApiCallResult result = apiCallService.execute(command);
		return ResponseEntity.ok(result);
	}
}

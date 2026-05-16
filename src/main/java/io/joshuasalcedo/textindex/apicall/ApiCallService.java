package io.joshuasalcedo.textindex.apicall;

import io.joshuasalcedo.textindex.text.Text;
import io.joshuasalcedo.textindex.text.TextCommandService;
import io.joshuasalcedo.textindex.text.TextRepository;
import io.joshuasalcedo.textindex.text.TextSummary;
import io.joshuasalcedo.textindex.valueobject.Source;
import io.joshuasalcedo.textindex.valueobject.SourceType;
import io.joshuasalcedo.textindex.valueobject.TextId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

/**
 * Executes outbound REST calls described by {@link ApiCallCommand} and persists the
 * response body as a Text. The source is always {@link SourceType#API} with the target
 * URL recorded as the source name — this is the <em>only</em> path that produces an
 * {@code API}-sourced text.
 * <p>
 * Failures don't swallow data: if the upstream returned a body (any non-2xx with content,
 * or a transport hiccup that surfaced a partial response), the body is still stored so the
 * raw payload is available for inspection later. The {@link ApiCallResult} carries a
 * human-readable {@code message} so the caller knows what went wrong.
 */
@Service
public class ApiCallService {

	private static final Logger log = LoggerFactory.getLogger(ApiCallService.class);

	private final RestClient restClient;
	private final TextCommandService commandService;
	private final TextRepository textRepository;

	public ApiCallService(
			TextCommandService commandService,
			TextRepository textRepository) {
		this.restClient = RestClient.builder().build();
		this.commandService = commandService;
		this.textRepository = textRepository;
	}

	public ApiCallResult execute(ApiCallCommand command) {
		URI uri = buildUri(command);
		RestClient.RequestBodySpec spec = restClient
				.method(command.method())
				.uri(uri)
				.headers(h -> {
					if (command.headers() != null) command.headers().forEach(h::set);
				});
		if (command.body() != null && !command.body().isEmpty()) {
			spec.body(command.body());
		}

		try {
			ResponseEntity<String> response = spec.retrieve().toEntity(String.class);
			int status = response.getStatusCode().value();
			String body = response.getBody();
			TextSummary saved = persist(command, body, status, null);
			log.info("API call ok method={} url={} status={} textId={}",
					command.method(), uri, status, saved == null ? null : saved.id());
			return ApiCallResult.success(status, saved);
		} catch (RestClientResponseException e) {
			HttpStatusCode statusCode = e.getStatusCode();
			String body = e.getResponseBodyAsString();
			TextSummary saved = persist(command, body, statusCode.value(), statusCode);
			String message = "Upstream returned " + statusCode.value() + " " + e.getStatusText();
			log.warn("API call failed method={} url={} status={} textId={}",
					command.method(), uri, statusCode.value(),
					saved == null ? null : saved.id());
			return ApiCallResult.failed(statusCode.value(), message, saved);
		} catch (ResourceAccessException e) {
			log.warn("API call could not reach upstream method={} url={} cause={}",
					command.method(), uri, e.getMessage());
			return ApiCallResult.failed(0, "Could not reach upstream: " + e.getMessage(), null);
		} catch (Exception e) {
			log.error("Unexpected error executing API call method={} url={}",
					command.method(), uri, e);
			return ApiCallResult.failed(0, "Unexpected error: " + e.getMessage(), null);
		}
	}

	private TextSummary persist(ApiCallCommand command, String body, int status, HttpStatusCode failureStatus) {
		if (body == null || body.isEmpty()) return null;
		String label = command.method() + " " + command.url()
				+ (failureStatus == null ? "" : " [HTTP " + status + "]");
		Source source = Source.of(SourceType.API, label);
		TextId id = commandService.create(body, source);
		return textRepository.findById(id).map(this::toSummary).orElse(null);
	}

	private TextSummary toSummary(Text text) {
		return TextSummary.from(text);
	}

	private URI buildUri(ApiCallCommand command) {
		UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(command.url());
		Map<String, String> qp = command.queryParams();
		if (qp != null) qp.forEach(builder::queryParam);
		return builder.build(true).toUri();
	}
}

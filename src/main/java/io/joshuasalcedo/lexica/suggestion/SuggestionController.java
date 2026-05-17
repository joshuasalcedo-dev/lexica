package io.joshuasalcedo.lexica.suggestion;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * HTTP twin of the {@code /ws/suggest} WebSocket. Provided so non-browser
 * clients (the native Windows sidecar in particular) can ask for next-word
 * suggestions without needing a WebSocket client.
 */
@RestController
@RequestMapping("/texts")
@Tag(name = "Suggestions", description = "Next-word suggestions over plain HTTP.")
public class SuggestionController {

	private final SuggestionService service;

	public SuggestionController(SuggestionService service) {
		this.service = service;
	}

	@Operation(summary = "Top next-word suggestions for the given prefix")
	@GetMapping("/suggest")
	public List<Suggestion> suggest(
			@Parameter(description = "What the user has typed so far") @RequestParam("prefix") String prefix,
			@Parameter(description = "Max suggestions to return") @RequestParam(value = "limit", defaultValue = "5") int limit,
			@Parameter(description = "Optional source filter") @RequestParam(value = "source", required = false) String source) {
		return service.suggest(prefix, source, limit);
	}
}

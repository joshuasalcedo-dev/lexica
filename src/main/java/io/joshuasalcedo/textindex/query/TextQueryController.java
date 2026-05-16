package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.valueobject.TextId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-side API. Pulls the decompressed content (and metadata) out of Elasticsearch.
 * <ul>
 *   <li>{@code GET /texts/{id}/content} — full {@link TextContent} JSON</li>
 *   <li>{@code GET /texts/{id}/raw} — just the decompressed text, as {@code text/plain}</li>
 *   <li>{@code GET /texts/search?q=...} — full-text search</li>
 *   <li>{@code GET /texts/by-language?lang=en} — filter by detected natural language</li>
 * </ul>
 */
@RestController
@RequestMapping("/texts")
@Tag(name = "Text content", description = "Read-side: fetches decompressed text content and search.")
public class TextQueryController {

	private final TextQueryService queryService;

	public TextQueryController(TextQueryService queryService) {
		this.queryService = queryService;
	}

	@Operation(summary = "Fetch a single text's decompressed content + metadata")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Found"),
			@ApiResponse(responseCode = "404", description = "Not indexed yet (projection still in flight) or unknown id", content = @Content)
	})
	@GetMapping(path = "/{id}/content", produces = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<TextContent> content(
			@Parameter(description = "Text id (UUID)") @PathVariable String id) {
		return queryService.findById(TextId.of(id))
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}

	@Operation(summary = "Fetch just the raw decompressed text as text/plain")
	@GetMapping(path = "/{id}/raw", produces = MediaType.TEXT_PLAIN_VALUE)
	public ResponseEntity<String> raw(@PathVariable String id) {
		return queryService.findById(TextId.of(id))
				.map(c -> ResponseEntity.ok(c.content()))
				.orElseGet(() -> ResponseEntity.notFound().build());
	}

	@Operation(summary = "Full-text search across indexed content")
	@GetMapping(path = "/search", produces = MediaType.APPLICATION_JSON_VALUE)
	public Page<TextContent> search(
			@Parameter(description = "Search query") @RequestParam("q") String query,
			Pageable pageable) {
		return queryService.search(query, pageable);
	}

	@Operation(summary = "List texts in a given natural language (ISO 639-1 code)")
	@GetMapping(path = "/by-language", produces = MediaType.APPLICATION_JSON_VALUE)
	public Page<TextContent> byLanguage(
			@Parameter(description = "ISO 639-1 code, lowercase (e.g. en, fr)") @RequestParam("lang") String language,
			Pageable pageable) {
		return queryService.findByLanguage(language, pageable);
	}
}

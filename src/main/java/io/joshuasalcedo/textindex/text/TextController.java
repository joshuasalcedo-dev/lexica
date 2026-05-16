package io.joshuasalcedo.textindex.text;

import io.joshuasalcedo.textindex.valueobject.Source;
import io.joshuasalcedo.textindex.valueobject.SourceType;
import io.joshuasalcedo.textindex.valueobject.TextId;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Command-side HTTP API.
 * <ul>
 *   <li>{@code POST /texts} (text/plain or application/json string) — one text from the body.
 *       Source defaults to {@code API}; override via the {@code X-Source-Type} header
 *       (e.g. {@code CLIPBOARD}, {@code MANUAL}).</li>
 *   <li>{@code POST /texts/batch} (application/json array of strings) — many texts at once.</li>
 *   <li>{@code POST /texts/upload} (multipart/form-data, field {@code file}) — one text from
 *       an uploaded file; source is {@code FILE} with the original filename.</li>
 *   <li>{@code GET  /texts/{id}} — fetch the Postgres row (audit view, not the content)</li>
 *   <li>{@code GET  /texts} — list rows ordered by createdAt desc</li>
 * </ul>
 * Search and decompression-enabled retrieval live on the query-side controller.
 */
@RestController
@RequestMapping("/texts")
@Tag(name = "Texts", description = "Command-side API for creating and listing texts.")
public class TextController {

	private final TextCommandService commandService;
	private final TextRepository repository;

	public TextController(TextCommandService commandService, TextRepository repository) {
		this.commandService = commandService;
		this.repository = repository;
	}

	@Operation(
			summary = "Create a text from a plain-text body",
			description = "Stores the raw request body as a new text. Source defaults to API; override via X-Source-Type / X-Source-Name headers.")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "Created"),
			@ApiResponse(responseCode = "400", description = "Invalid input", content = @Content)
	})
	@PostMapping(consumes = MediaType.TEXT_PLAIN_VALUE)
	public ResponseEntity<TextSummary> createFromText(
			@RequestBody(required = true) String value,
			@Parameter(description = "Origin of this text", schema = @Schema(implementation = SourceType.class))
			@RequestHeader(value = "X-Source-Type", required = false) SourceType sourceType,
			@Parameter(description = "Optional human-readable label for the source (filename, URL, etc.)")
			@RequestHeader(value = "X-Source-Name", required = false) String sourceName) {
		return created(commandService.create(value, resolve(sourceType, sourceName)));
	}

	@Operation(
			summary = "Create a text from a JSON string body",
			description = "Same as the text/plain variant but accepts a JSON string literal (e.g. \"hello\").")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "Created"),
			@ApiResponse(responseCode = "400", description = "Invalid JSON", content = @Content)
	})
	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<TextSummary> createFromJsonString(
			@RequestBody String value,
			@Parameter(description = "Origin of this text", schema = @Schema(implementation = SourceType.class))
			@RequestHeader(value = "X-Source-Type", required = false) SourceType sourceType,
			@Parameter(description = "Optional human-readable label for the source")
			@RequestHeader(value = "X-Source-Name", required = false) String sourceName) {
		return created(commandService.create(value, resolve(sourceType, sourceName)));
	}

	@Operation(
			summary = "Create many texts at once",
			description = "Accepts a JSON array of strings; each element becomes its own text. All share the same source.")
	@ApiResponse(responseCode = "201", description = "All texts created")
	@PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<List<TextSummary>> createBatch(
			@RequestBody List<String> values,
			@Parameter(description = "Origin shared by every text in the batch", schema = @Schema(implementation = SourceType.class))
			@RequestHeader(value = "X-Source-Type", required = false) SourceType sourceType,
			@RequestHeader(value = "X-Source-Name", required = false) String sourceName) {
		Source source = resolve(sourceType, sourceName);
		List<TextSummary> summaries = values.stream()
				.map(v -> commandService.create(v, source))
				.map(repository::findById)
				.map(opt -> opt.map(TextSummary::from).orElseThrow())
				.toList();
		return ResponseEntity.status(201).body(summaries);
	}

	@Operation(
			summary = "Create a text from an uploaded file",
			description = "Reads the file bytes as UTF-8 and stores them as a single text. Source is FILE with the original filename.")
	@ApiResponses({
			@ApiResponse(responseCode = "201", description = "Created"),
			@ApiResponse(responseCode = "400", description = "Empty file", content = @Content)
	})
	@PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<TextSummary> createFromFile(
			@Parameter(description = "File to ingest (UTF-8 decoded)") @RequestParam("file") MultipartFile file) throws IOException {
		if (file.isEmpty()) {
			return ResponseEntity.badRequest().build();
		}
		String value = new String(file.getBytes(), StandardCharsets.UTF_8);
		Source source = Source.of(SourceType.FILE, file.getOriginalFilename());
		return created(commandService.create(value, source));
	}

	@Operation(summary = "Fetch a single text by id (metadata only — no content)")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Found"),
			@ApiResponse(responseCode = "404", description = "Not found", content = @Content)
	})
	@GetMapping("/{id}")
	public ResponseEntity<TextSummary> get(
			@Parameter(description = "Text id (UUID)") @PathVariable String id) {
		return repository.findById(TextId.of(id))
				.map(TextSummary::from)
				.map(ResponseEntity::ok)
				.orElseGet(() -> ResponseEntity.notFound().build());
	}

	@Operation(summary = "List texts, newest first", description = "Returns a paged list of TextSummary records.")
	@GetMapping
	public Page<TextSummary> list(Pageable pageable) {
		return repository.findAllByOrderByCreatedAtDesc(pageable).map(TextSummary::from);
	}

	private Source resolve(SourceType type, String name) {
		if (type == SourceType.API) {
			throw new IllegalArgumentException(
					"SourceType.API is reserved for outbound REST results — use POST /api-calls instead");
		}
		return Source.of(type == null ? SourceType.MANUAL : type, name);
	}

	private ResponseEntity<TextSummary> created(TextId id) {
		var summary = repository.findById(id).map(TextSummary::from).orElseThrow();
		URI location = ServletUriComponentsBuilder.fromCurrentRequestUri()
				.path("/{id}")
				.buildAndExpand(id.asString())
				.toUri();
		return ResponseEntity.created(location).body(summary);
	}
}

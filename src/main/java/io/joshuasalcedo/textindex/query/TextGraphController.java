package io.joshuasalcedo.textindex.query;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Read-only views over the Elasticsearch index intended for a "node map" UI.
 * <ul>
 *   <li>{@code GET /texts/graph/terms?size=N} — top N tokens across the corpus</li>
 *   <li>{@code GET /texts/graph/shingles?size=N} — top N 2-3 word sequences</li>
 *   <li>{@code GET /texts/graph/sources} — counts by source type</li>
 *   <li>{@code GET /texts/graph/languages} — counts by detected language</li>
 *   <li>{@code GET /texts/graph?maxTexts=M&topTerms=N} — heterogeneous node-link graph</li>
 * </ul>
 */
@RestController
@RequestMapping("/texts/graph")
@Tag(name = "Text graph", description = "Aggregated views over the index for the node-map UI.")
public class TextGraphController {

	private final TextGraphService graphService;

	public TextGraphController(TextGraphService graphService) {
		this.graphService = graphService;
	}

	@Operation(summary = "Top tokens across the corpus", description = "Terms aggregation on content.tokens (lowercased single words).")
	@GetMapping("/terms")
	public List<TermCount> terms(
			@Parameter(description = "Number of terms to return") @RequestParam(defaultValue = "20") int size) {
		return graphService.topTerms(size);
	}

	@Operation(summary = "Top 2-3 word sequences", description = "Terms aggregation on content.shingles (2-3 word phrase tokens).")
	@GetMapping("/shingles")
	public List<TermCount> shingles(
			@Parameter(description = "Number of shingles to return") @RequestParam(defaultValue = "20") int size) {
		return graphService.topShingles(size);
	}

	@Operation(summary = "Counts by source type")
	@GetMapping("/sources")
	public List<TermCount> sources() {
		return graphService.topSources();
	}

	@Operation(summary = "Counts by detected natural language")
	@GetMapping("/languages")
	public List<TermCount> languages() {
		return graphService.topLanguages();
	}

	@Operation(summary = "Counts by content type (NATURAL_LANGUAGE, SOURCE_CODE, JSON, ...)")
	@GetMapping("/content-types")
	public List<TermCount> contentTypes() {
		return graphService.topContentTypes();
	}

	@Operation(summary = "Counts by detected programming language (for SOURCE_CODE texts)")
	@GetMapping("/programming-languages")
	public List<TermCount> programmingLanguages() {
		return graphService.topProgrammingLanguages();
	}

	@Operation(
			summary = "Heterogeneous node-link graph",
			description = "Returns nodes (TEXT, SOURCE, LANGUAGE, TERM) and edges (HAS_SOURCE, IN_LANGUAGE, CONTAINS_TERM) for the latest texts.")
	@GetMapping
	public TextGraph graph(
			@Parameter(description = "How many recent texts to include as TEXT nodes") @RequestParam(defaultValue = "50") int maxTexts,
			@Parameter(description = "How many globally common terms to include as TERM nodes") @RequestParam(defaultValue = "20") int topTerms) {
		return graphService.buildGraph(maxTexts, topTerms);
	}
}

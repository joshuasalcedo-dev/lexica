package io.joshuasalcedo.textindex.query;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import io.joshuasalcedo.textindex.compression.CompressionService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregation;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Builds aggregated views over the Elasticsearch index for the "node map" UI.
 * <ul>
 *   <li>{@link #topTerms(int)} / {@link #topShingles(int)} — most common tokens / 2-3 word
 *       sequences across the corpus (terms aggregation backed by {@code content.tokens}
 *       and {@code content.shingles}).</li>
 *   <li>{@link #topSources()} / {@link #topLanguages()} — facet counts by source type and
 *       detected language.</li>
 *   <li>{@link #buildGraph(int, int)} — heterogeneous graph of recent texts linked to their
 *       source, language, and top terms.</li>
 * </ul>
 */
@Service
public class TextGraphService {

	private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{Nd}]+");

	private final ElasticsearchOperations operations;
	private final TextValueRepository repository;
	private final CompressionService compressionService;

	public TextGraphService(
			ElasticsearchOperations operations,
			TextValueRepository repository,
			CompressionService compressionService) {
		this.operations = operations;
		this.repository = repository;
		this.compressionService = compressionService;
	}

	public List<TermCount> topTerms(int size) {
		return termsAggregation("content.tokens", Math.max(1, size));
	}

	public List<TermCount> topShingles(int size) {
		return termsAggregation("content.shingles", Math.max(1, size));
	}

	public List<TermCount> topSources() {
		return termsAggregation("sourceType", 20);
	}

	public List<TermCount> topLanguages() {
		return termsAggregation("language", 50);
	}

	public List<TermCount> topContentTypes() {
		return termsAggregation("contentType", 50);
	}

	public List<TermCount> topProgrammingLanguages() {
		return termsAggregation("programmingLanguage", 50);
	}

	public TextGraph buildGraph(int maxTexts, int topTerms) {
		int textCount = Math.max(1, Math.min(maxTexts, 200));
		List<TermCount> globalTerms = topTerms(Math.max(1, Math.min(topTerms, 100)));
		Set<String> topTermSet = new HashSet<>();
		for (TermCount tc : globalTerms) topTermSet.add(tc.term());

		List<TextValue> latest = repository
				.findAll(PageRequest.of(0, textCount))
				.getContent();

		List<GraphNode> nodes = new ArrayList<>();
		List<GraphEdge> edges = new ArrayList<>();
		Set<String> emittedNodeIds = new HashSet<>();

		for (TermCount tc : globalTerms) {
			GraphNode node = GraphNode.term(tc.term(), tc.count());
			if (emittedNodeIds.add(node.id())) nodes.add(node);
		}

		for (TextValue value : latest) {
			GraphNode textNode = GraphNode.text(value.getId());
			if (emittedNodeIds.add(textNode.id())) nodes.add(textNode);

			String sourceType = value.getSourceType() == null ? null : value.getSourceType().name();
			if (sourceType != null) {
				GraphNode srcNode = GraphNode.source(sourceType, value.getSourceName());
				if (emittedNodeIds.add(srcNode.id())) nodes.add(srcNode);
				edges.add(GraphEdge.of(textNode.id(), srcNode.id(), GraphEdge.EdgeType.HAS_SOURCE));
			}

			String language = value.getLanguage();
			if (language != null && !language.isBlank()) {
				GraphNode langNode = GraphNode.language(language);
				if (emittedNodeIds.add(langNode.id())) nodes.add(langNode);
				edges.add(GraphEdge.of(textNode.id(), langNode.id(), GraphEdge.EdgeType.IN_LANGUAGE));
			}

			if (value.getContentType() != null) {
				GraphNode kindNode = GraphNode.contentType(value.getContentType().name());
				if (emittedNodeIds.add(kindNode.id())) nodes.add(kindNode);
				edges.add(GraphEdge.of(textNode.id(), kindNode.id(), GraphEdge.EdgeType.HAS_CONTENT_TYPE));
			}

			var plang = value.getProgrammingLanguage();
			if (plang != null && plang != io.joshuasalcedo.textindex.detection.ProgrammingLanguage.NONE) {
				GraphNode plangNode = GraphNode.programmingLanguage(plang.name());
				if (emittedNodeIds.add(plangNode.id())) nodes.add(plangNode);
				edges.add(GraphEdge.of(textNode.id(), plangNode.id(), GraphEdge.EdgeType.WRITTEN_IN));
			}

			String content = decompressedContent(value);
			if (content == null) continue;
			Set<String> seenInThisDoc = new HashSet<>();
			var matcher = WORD.matcher(content);
			while (matcher.find()) {
				String token = matcher.group().toLowerCase(Locale.ROOT);
				if (topTermSet.contains(token) && seenInThisDoc.add(token)) {
					edges.add(GraphEdge.of(
							textNode.id(),
							"term:" + token,
							GraphEdge.EdgeType.CONTAINS_TERM));
				}
			}
		}

		return new TextGraph(nodes, edges);
	}

	private String decompressedContent(TextValue value) {
		if (value.getContent() != null) return value.getContent();
		if (value.getCompressedData() == null) return null;
		return compressionService.decompress(value.toCompressedValue());
	}

	private List<TermCount> termsAggregation(String field, int size) {
		String aggName = "tc";
		NativeQuery query = NativeQuery.builder()
				.withQuery(q -> q.matchAll(m -> m))
				.withAggregation(aggName, Aggregation.of(a -> a.terms(t -> t.field(field).size(size))))
				.withMaxResults(0)
				.build();

		SearchHits<TextValue> hits = operations.search(query, TextValue.class);
		var aggregations = (ElasticsearchAggregations) hits.getAggregations();
		if (aggregations == null) return List.of();

		ElasticsearchAggregation agg = aggregations.get(aggName);
		if (agg == null) return List.of();

		var sterms = agg.aggregation().getAggregate().sterms();
		List<TermCount> out = new ArrayList<>();
		for (StringTermsBucket bucket : sterms.buckets().array()) {
			out.add(new TermCount(bucket.key().stringValue(), bucket.docCount()));
		}
		return out;
	}
}

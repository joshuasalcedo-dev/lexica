package io.joshuasalcedo.textindex.suggestion;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import io.joshuasalcedo.textindex.query.TextValue;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregation;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Statistical next-word suggester. Uses the {@code content.shingles} field (2-3 word
 * sequences) as an in-place bigram/trigram model over the user's own corpus.
 * <p>
 * For each call:
 * <ol>
 *   <li>Anchor on the last word of the prefix.</li>
 *   <li>Restrict the candidate set to documents that contain the anchor (cheap).</li>
 *   <li>Aggregate the top shingles in those docs.</li>
 *   <li>Keep shingles that start with the anchor and extract what follows.</li>
 * </ol>
 * This is not generative — it only returns continuations you've already typed. Swap in an
 * LLM later for "novel" suggestions.
 */
@Service
public class SuggestionService {

	private static final int MAX_SHINGLE_CANDIDATES = 500;
	private static final int DEFAULT_LIMIT = 5;

	private final ElasticsearchOperations operations;

	public SuggestionService(ElasticsearchOperations operations) {
		this.operations = operations;
	}

	public List<Suggestion> suggest(String prefix, String source, Integer limit) {
		if (prefix == null || prefix.isBlank()) return List.of();
		int max = limit == null || limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, 50);

		String[] words = prefix.trim().toLowerCase(Locale.ROOT).split("\\s+");
		if (words.length == 0) return List.of();
		String anchor = words[words.length - 1];
		String anchorWithSpace = anchor + " ";

		NativeQueryBuilder qb = NativeQuery.builder()
				.withQuery(q -> q.match(m -> m.field("content.tokens").query(anchor)))
				.withAggregation("sh", Aggregation.of(a -> a.terms(t -> t
						.field("content.shingles")
						.size(MAX_SHINGLE_CANDIDATES))))
				.withMaxResults(0);

		if (source != null && !source.isBlank()) {
			final String src = source;
			qb.withFilter(q -> q.term(t -> t.field("sourceName").value(src)));
		}

		SearchHits<TextValue> hits = operations.search(qb.build(), TextValue.class);
		ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
		if (aggregations == null) return List.of();

		ElasticsearchAggregation agg = aggregations.get("sh");
		if (agg == null) return List.of();

		var sterms = agg.aggregation().getAggregate().sterms();
		List<Suggestion> out = new ArrayList<>();
		for (StringTermsBucket bucket : sterms.buckets().array()) {
			String key = bucket.key().stringValue();
			if (!key.startsWith(anchorWithSpace)) continue;
			String continuation = key.substring(anchorWithSpace.length()).trim();
			if (continuation.isEmpty()) continue;
			out.add(new Suggestion(continuation, bucket.docCount()));
			if (out.size() >= max) break;
		}
		return out;
	}
}

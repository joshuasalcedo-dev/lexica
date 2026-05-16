package io.joshuasalcedo.textindex.query;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.elasticsearch.annotations.Query;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * Elasticsearch-backed repository for {@link TextValue}.
 * <p>
 * Spring Data Elasticsearch generates the implementation; derived query methods are
 * preferred over {@code @Query} where possible because they're refactor-safe.
 */
@Repository
public interface TextValueRepository extends ElasticsearchRepository<TextValue, String> {

	/** Deduplication lookup — returns the first match by content hash. */
	Optional<TextValue> findFirstByHash(String hash);

	/** Filter by detected language code. */
	Page<TextValue> findByLanguage(String language, Pageable pageable);

	/**
	 * Type-as-you-search across the indexed content. Uses ES's {@code search_as_you_type}
	 * field on {@code content.search} plus its auto-generated {@code _2gram}, {@code _3gram},
	 * and {@code _index_prefix} sub-fields. Matches whole words, partial words, and partial
	 * phrases at the start, ranked by BM25.
	 */
	@Query("""
			{
			  "multi_match": {
			    "query": "?0",
			    "type": "bool_prefix",
			    "fields": [
			      "content.search",
			      "content.search._2gram",
			      "content.search._3gram"
			    ]
			  }
			}
			""")
	Page<TextValue> searchContent(String query, Pageable pageable);
}

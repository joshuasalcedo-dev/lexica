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
	 * Full-text search with optional language filter and BM25 ranking (the ES default).
	 * Highlighting and aggregations belong in a dedicated service that talks directly to
	 * {@code ElasticsearchOperations}; this method covers the common case.
	 */
	@Query("""
			{
			  "bool": {
			    "must": [
			      { "match": { "content": { "query": "?0", "operator": "and" } } }
			    ]
			  }
			}
			""")
	Page<TextValue> searchContent(String query, Pageable pageable);
}

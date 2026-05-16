package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.compression.CompressionService;
import io.joshuasalcedo.textindex.id.TextId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Read-side service. Loads {@link TextValue} documents from Elasticsearch and decompresses
 * them lazily into {@link TextContent} for API responses.
 * <p>
 * Decompression only happens for documents the caller actually consumes — for paged
 * search results, the {@link Page#map} call applies it per element so callers that only
 * read metadata don't pay the cost.
 */
@Service
public class TextQueryService {

	private final TextValueRepository repository;
	private final CompressionService compressionService;

	public TextQueryService(TextValueRepository repository, CompressionService compressionService) {
		this.repository = repository;
		this.compressionService = compressionService;
	}

	public Optional<TextContent> findById(TextId id) {
		return repository.findById(id.value().toString()).map(this::toContent);
	}

	public Page<TextContent> search(String query, Pageable pageable) {
		return repository.searchContent(query, pageable).map(this::toContent);
	}

	public Page<TextContent> findByLanguage(String language, Pageable pageable) {
		return repository.findByLanguage(language, pageable).map(this::toContent);
	}

	private TextContent toContent(TextValue v) {
		String decompressed = compressionService.decompress(v.toCompressedValue());
		return new TextContent(
				v.textId(),
				decompressed,
				v.getOriginalSize(),
				v.getCompressedSize(),
				v.getLanguage(),
				v.getType(),
				v.getCreatedAt());
	}
}

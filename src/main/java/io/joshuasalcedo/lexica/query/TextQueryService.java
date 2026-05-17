package io.joshuasalcedo.lexica.query;

import io.joshuasalcedo.lexica.valueobject.TextId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Read-side service. Loads {@link TextValue} documents from Elasticsearch and projects
 * them into the API-facing {@link TextContent} record.
 */
@Service
public class TextQueryService {

	private final TextValueRepository repository;

	public TextQueryService(TextValueRepository repository) {
		this.repository = repository;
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
		return new TextContent(
				v.textId(),
				v.getContent(),
				v.getSizeBytes(),
				v.getLanguage(),
				v.getContentType(),
				v.getProgrammingLanguage(),
				v.getCreatedAt());
	}
}

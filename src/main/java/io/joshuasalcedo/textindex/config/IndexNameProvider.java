package io.joshuasalcedo.textindex.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves the Elasticsearch index name at startup.
 * <p>
 * Referenced from {@code @Document(indexName = "#{@indexNameProvider.textIndex()}")} so
 * environments can use different indices ({@code texts-dev}, {@code texts-prod}, etc.)
 * without touching the entity.
 */
@Component("indexNameProvider")
public class IndexNameProvider {

	private final String textIndex;

	public IndexNameProvider(@Value("${textindex.elasticsearch.index:texts}") String textIndex) {
		this.textIndex = textIndex;
	}

	public String textIndex() {
		return textIndex;
	}
}

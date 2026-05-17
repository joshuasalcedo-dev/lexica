package io.joshuasalcedo.lexica.query;

import io.joshuasalcedo.lexica.detection.ContentType;
import io.joshuasalcedo.lexica.detection.ProgrammingLanguage;
import io.joshuasalcedo.lexica.valueobject.SourceType;
import io.joshuasalcedo.lexica.valueobject.TextId;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;
import org.springframework.data.elasticsearch.annotations.InnerField;
import org.springframework.data.elasticsearch.annotations.MultiField;
import org.springframework.data.elasticsearch.annotations.Setting;
import org.springframework.data.elasticsearch.annotations.TermVector;

import java.time.Instant;
import java.util.UUID;

/**
 * Elasticsearch document for the query side. Holds the original text plus everything
 * needed for search, classification facets, and the node-map graph.
 * <p>
 * Sub-fields on {@code content}:
 * <ul>
 *   <li>{@code content.tokens} — lowercased single tokens, {@code fielddata} on for
 *       terms aggregations ("most common words").</li>
 *   <li>{@code content.shingles} — 2-3 word shingles with term vectors, drives the
 *       next-word suggester.</li>
 *   <li>{@code content.search} — {@code search_as_you_type} field for prefix /
 *       bool-prefix search.</li>
 * </ul>
 */
@Document(indexName = "#{@indexNameProvider.textIndex()}", createIndex = true)
@Setting(settingPath = "elasticsearch/text-settings.json")
public class TextValue {

	@Id
	private String id;

	/** Optimistic concurrency control via ES sequence number / primary term. */
	@Version
	private Long version;

	@MultiField(
			mainField = @Field(type = FieldType.Text, analyzer = "standard"),
			otherFields = {
					@InnerField(suffix = "tokens", type = FieldType.Text, analyzer = "lower_tokens", fielddata = true),
					@InnerField(suffix = "shingles", type = FieldType.Text, analyzer = "lower_shingles", fielddata = true, termVector = TermVector.yes),
					@InnerField(suffix = "search", type = FieldType.Search_As_You_Type)
			})
	private String content;

	/** SHA-256 of the original UTF-8 bytes. Used for deduplication. */
	@Field(type = FieldType.Keyword)
	private String hash;

	/** UTF-8 byte length of the original content. */
	@Field(type = FieldType.Long)
	private long sizeBytes;

	/** ISO 639-1 language code, lowercase. */
	@Field(type = FieldType.Keyword)
	private String language;

	@Field(type = FieldType.Keyword)
	private ContentType contentType;

	@Field(type = FieldType.Keyword)
	private ProgrammingLanguage programmingLanguage;

	@Field(type = FieldType.Keyword)
	private SourceType sourceType;

	@Field(type = FieldType.Keyword)
	private String sourceName;

	@Field(type = FieldType.Date)
	private Instant createdAt;

	@Field(type = FieldType.Date)
	private Instant indexedAt;

	public TextValue() {
		// Required by Spring Data Elasticsearch.
	}

	// ---- factory ---------------------------------------------------------

	public static TextValue of(
			TextId id,
			String content,
			String hash,
			long sizeBytes,
			String language,
			ContentType contentType,
			ProgrammingLanguage programmingLanguage,
			SourceType sourceType,
			String sourceName,
			Instant createdAt) {
		var v = new TextValue();
		v.id = id.value().toString();
		v.content = content;
		v.hash = hash;
		v.sizeBytes = sizeBytes;
		v.language = language;
		v.contentType = contentType;
		v.programmingLanguage = programmingLanguage;
		v.sourceType = sourceType;
		v.sourceName = sourceName;
		v.createdAt = createdAt;
		v.indexedAt = Instant.now();
		return v;
	}

	// ---- query-side conveniences -----------------------------------------

	public TextId textId() {
		return new TextId(UUID.fromString(id));
	}

	// ---- accessors -------------------------------------------------------

	public String getId() { return id; }
	public void setId(String id) { this.id = id; }

	public Long getVersion() { return version; }
	public void setVersion(Long version) { this.version = version; }

	public String getContent() { return content; }
	public void setContent(String content) { this.content = content; }

	public String getHash() { return hash; }
	public void setHash(String hash) { this.hash = hash; }

	public long getSizeBytes() { return sizeBytes; }
	public void setSizeBytes(long sizeBytes) { this.sizeBytes = sizeBytes; }

	public String getLanguage() { return language; }
	public void setLanguage(String language) { this.language = language; }

	public ContentType getContentType() { return contentType; }
	public void setContentType(ContentType contentType) { this.contentType = contentType; }

	public ProgrammingLanguage getProgrammingLanguage() { return programmingLanguage; }
	public void setProgrammingLanguage(ProgrammingLanguage programmingLanguage) { this.programmingLanguage = programmingLanguage; }

	public SourceType getSourceType() { return sourceType; }
	public void setSourceType(SourceType sourceType) { this.sourceType = sourceType; }

	public String getSourceName() { return sourceName; }
	public void setSourceName(String sourceName) { this.sourceName = sourceName; }

	public Instant getCreatedAt() { return createdAt; }
	public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

	public Instant getIndexedAt() { return indexedAt; }
	public void setIndexedAt(Instant indexedAt) { this.indexedAt = indexedAt; }
}

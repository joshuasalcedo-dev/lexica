package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.compression.CompressionAlgorithm;
import io.joshuasalcedo.textindex.detection.ContentType;
import io.joshuasalcedo.textindex.detection.ProgrammingLanguage;
import io.joshuasalcedo.textindex.valueobject.SourceType;
import io.joshuasalcedo.textindex.valueobject.TextId;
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
 * Elasticsearch document holding everything the query side needs:
 * <ul>
 *   <li>Searchable text (analyzed, not stored verbatim) — drives the search index</li>
 *   <li>Compressed bytes (Base64-encoded {@code binary} field) — the source of truth for content</li>
 *   <li>Metadata (language, type, hash, sizes, timestamps) — for filtering and facets</li>
 * </ul>
 * The mapping uses a custom analyzer chain configured in {@code elasticsearch/text-settings.json},
 * but the per-field analyzer is selected based on the detected language at index time using
 * {@code multi_field} mappings. For simplicity the default {@code standard} analyzer is used here;
 * extend with per-language sub-fields as needed.
 */
@Document(indexName = "#{@indexNameProvider.textIndex()}", createIndex = true)
@Setting(settingPath = "elasticsearch/text-settings.json")
public class TextValue {

	@Id
	private String id;

	/** Optimistic concurrency control via ES sequence number / primary term. */
	@Version
	private Long version;

	/**
	 * The original text, analyzed for full-text search. Not stored verbatim — clients that
	 * need the original retrieve {@link #compressedData} and decompress it.
	 * <p>
	 * Sub-fields:
	 * <ul>
	 *   <li>{@code content.tokens} — lowercased single tokens with English stopwords removed,
	 *       {@code fielddata} on so terms aggregations work (drives "most common words").</li>
	 *   <li>{@code content.shingles} — 2-3 word shingles for phrase-level analysis, with
	 *       term vectors enabled to back per-doc top-sequence extraction.</li>
	 * </ul>
	 */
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

	/** Compressed payload, Base64-encoded by Elasticsearch's binary field type. */
	@Field(type = FieldType.Binary)
	private byte[] compressedData;

	@Field(type = FieldType.Keyword)
	private CompressionAlgorithm compressionAlgorithm;

	@Field(type = FieldType.Long)
	private long originalSize;

	@Field(type = FieldType.Long)
	private long compressedSize;

	/** ISO 639-1 language code, lowercase. */
	@Field(type = FieldType.Keyword)
	private String language;

	/** @deprecated use {@link #contentType}. Retained for back-compat with old docs. */
	@Deprecated
	@Field(type = FieldType.Keyword)
	private String type;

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
			CompressedValue compressed,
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
		v.compressedData = compressed.data();
		v.compressionAlgorithm = compressed.algorithm();
		v.originalSize = compressed.originalSize();
		v.compressedSize = compressed.data().length;
		v.language = language;
		v.contentType = contentType;
		v.type = contentType == null ? null : contentType.name();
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

	public CompressedValue toCompressedValue() {
		return new CompressedValue(compressedData, compressionAlgorithm, originalSize);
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

	public byte[] getCompressedData() { return compressedData; }
	public void setCompressedData(byte[] compressedData) { this.compressedData = compressedData; }

	public CompressionAlgorithm getCompressionAlgorithm() { return compressionAlgorithm; }
	public void setCompressionAlgorithm(CompressionAlgorithm compressionAlgorithm) { this.compressionAlgorithm = compressionAlgorithm; }

	public long getOriginalSize() { return originalSize; }
	public void setOriginalSize(long originalSize) { this.originalSize = originalSize; }

	public long getCompressedSize() { return compressedSize; }
	public void setCompressedSize(long compressedSize) { this.compressedSize = compressedSize; }

	public String getLanguage() { return language; }
	public void setLanguage(String language) { this.language = language; }

	public String getType() { return type; }
	public void setType(String type) { this.type = type; }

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

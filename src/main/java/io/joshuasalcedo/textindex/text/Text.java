package io.joshuasalcedo.textindex.text;

import io.joshuasalcedo.textindex.valueobject.Source;
import io.joshuasalcedo.textindex.valueobject.SourceType;
import io.joshuasalcedo.textindex.valueobject.TextCreatedEvent;
import io.joshuasalcedo.textindex.valueobject.TextId;
import jakarta.persistence.AttributeOverride;
import jakarta.persistence.AttributeOverrides;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import org.springframework.data.domain.AbstractAggregateRoot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;

/**
 * Write-side aggregate. Persisted to Postgres via Spring Data JPA.
 * <p>
 * Holds only the durable, queryable-by-id metadata: identifier, content hash, and
 * creation timestamp. The actual content is carried on {@link TextCreatedEvent} and
 * projected to Elasticsearch by the read side; this keeps Postgres rows tiny and lets us
 * scale the read index independently.
 * <p>
 * Rows are insert-only — there is no update path. , is the only
 * way to instantiate a Text, and it registers a {@link TextCreatedEvent} which the
 * projector consumes after commit.
 */
@Entity
@Table(name = "text", indexes = {
		@Index(name = "idx_text_hash", columnList = "hash"),
		@Index(name = "idx_text_created_at", columnList = "created_at"),
		@Index(name = "idx_text_source_type", columnList = "source_type")
})
public class Text extends AbstractAggregateRoot<Text> {

	@EmbeddedId
	@AttributeOverride(name = "value", column = @Column(name = "id", nullable = false, updatable = false))
	private TextId id;

	@Column(name = "hash", nullable = false, length = 64, updatable = false)
	private String hash;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** UTF-8 byte length of the original content. Cheap to filter by; matches stored bytes. */
	@Column(name = "size_bytes", nullable = false, updatable = false)
	private long sizeBytes;

	@Embedded
	@AttributeOverrides({
			@AttributeOverride(name = "type", column = @Column(name = "source_type", nullable = false, updatable = false, length = 32)),
			@AttributeOverride(name = "name", column = @Column(name = "source_name", updatable = false))
	})
	private Source source;

	protected Text() {
		// Required by JPA. Do not call directly.
	}

	private Text(TextId id, String hash, long sizeBytes, Instant createdAt, Source source) {
		this.id = id;
		this.hash = hash;
		this.sizeBytes = sizeBytes;
		this.createdAt = createdAt;
		this.source = source;
	}

	public static Text create(String value, Source source) {
		if (value == null) {
			throw new IllegalArgumentException("text value must not be null");
		}
		if (source == null) {
			source = Source.of(SourceType.MANUAL);
		}
		byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
		Text text = new Text(TextId.generate(), sha256(bytes), bytes.length, Instant.now(), source);
		text.registerEvent(new TextCreatedEvent(text.id, value, source));
		return text;
	}

	public TextId id() { return id; }
	public String hash() { return hash; }
	public long sizeBytes() { return sizeBytes; }
	public Instant createdAt() { return createdAt; }
	public Source source() { return source; }

	private static String sha256(byte[] bytes) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hashBytes = digest.digest(bytes);
			StringBuilder hex = new StringBuilder(hashBytes.length * 2);
			for (byte b : hashBytes) {
				String h = Integer.toHexString(0xff & b);
				if (h.length() == 1) hex.append('0');
				hex.append(h);
			}
			return hex.toString();
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}
}
package io.joshuasalcedo.lexica.projection;

import io.joshuasalcedo.lexica.detection.ContentTypeDetectionService;
import io.joshuasalcedo.lexica.detection.LanguageDetectionService;
import io.joshuasalcedo.lexica.query.TextValue;
import io.joshuasalcedo.lexica.query.TextValueRepository;
import io.joshuasalcedo.lexica.valueobject.TextCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;

/**
 * Projects {@link TextCreatedEvent}s into Elasticsearch {@link TextValue} documents.
 * <p>
 * Why {@code AFTER_COMMIT}: the write-side aggregate is persisted in a transaction.
 * Projecting before commit would risk read-model divergence on rollback.
 * <p>
 * Why {@code @Async}: indexing + classification take a few ms; we don't want to block
 * the command thread. The API returns immediately and the projection runs in the
 * background.
 */
@Component
public class TextProjector {

	private static final Logger log = LoggerFactory.getLogger(TextProjector.class);

	private final LanguageDetectionService languageDetector;
	private final ContentTypeDetectionService typeDetector;
	private final TextValueRepository repository;
	private final ProjectionFailureHandler failureHandler;

	public TextProjector(
			LanguageDetectionService languageDetector,
			ContentTypeDetectionService typeDetector,
			TextValueRepository repository,
			ProjectionFailureHandler failureHandler) {
		this.languageDetector = languageDetector;
		this.typeDetector = typeDetector;
		this.repository = repository;
		this.failureHandler = failureHandler;
	}

	@Async("projectionExecutor")
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void on(TextCreatedEvent event) {
		String idStr = event.id().value().toString();
		long started = System.nanoTime();
		try {
			String content = event.value();
			byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
			String hash = sha256(bytes);

			if (repository.findFirstByHash(hash).isPresent()) {
				log.debug("Skipping projection for text {} — duplicate hash {}", idStr, hash);
				return;
			}

			String language = languageDetector.detect(content);
			var classification = typeDetector.detect(content);

			TextValue value = TextValue.of(
					event.id(),
					content,
					hash,
					bytes.length,
					language,
					classification.type(),
					classification.programmingLanguage(),
					event.source().type(),
					event.source().name(),
					Instant.now());

			repository.save(value);

			long elapsedMs = (System.nanoTime() - started) / 1_000_000;
			log.info("Indexed text id={} lang={} type={} programmingLanguage={} sizeBytes={} elapsedMs={}",
					idStr, language, classification.type(), classification.programmingLanguage(),
					bytes.length, elapsedMs);
		} catch (Exception e) {
			log.error("Projection failed for text id={}", idStr, e);
			failureHandler.handle(event, e);
		}
	}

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

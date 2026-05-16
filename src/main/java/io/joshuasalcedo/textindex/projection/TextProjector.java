package io.joshuasalcedo.textindex.projection;

import io.joshuasalcedo.textindex.compression.CompressionException;
import io.joshuasalcedo.textindex.compression.CompressionService;
import io.joshuasalcedo.textindex.detection.ContentTypeDetectionService;
import io.joshuasalcedo.textindex.detection.LanguageDetectionService;
import io.joshuasalcedo.textindex.query.CompressedValue;
import io.joshuasalcedo.textindex.query.TextValue;
import io.joshuasalcedo.textindex.query.TextValueRepository;
import io.joshuasalcedo.textindex.valueobject.TextCreatedEvent;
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
 * Why {@code AFTER_COMMIT}: the command-side {@code Text} aggregate is persisted in a
 * transaction. If we projected before commit and the transaction rolled back, the read
 * model would diverge from the write model. {@code AFTER_COMMIT} guarantees the aggregate
 * is durable before we index.
 * <p>
 * Why {@code @Async}: indexing involves a network call to Elasticsearch plus language
 * detection (a few ms). Doing it on the request thread would block the command response.
 * Async means the API can return 202 Accepted and the projection completes in the
 * background.
 * <p>
 * Failure handling: an indexing failure is logged with the full event context, and the
 * event is republished to a dead-letter topic (via {@link ProjectionFailureHandler}) for
 * retry. The command-side transaction has already committed, so we cannot fail the
 * write — recovery is asynchronous.
 */
@Component
public class TextProjector {

	private static final Logger log = LoggerFactory.getLogger(TextProjector.class);

	private final CompressionService compressionService;
	private final LanguageDetectionService languageDetector;
	private final ContentTypeDetectionService typeDetector;
	private final TextValueRepository repository;
	private final ProjectionFailureHandler failureHandler;

	public TextProjector(
			CompressionService compressionService,
			LanguageDetectionService languageDetector,
			ContentTypeDetectionService typeDetector,
			TextValueRepository repository,
			ProjectionFailureHandler failureHandler) {
		this.compressionService = compressionService;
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

			// Dedup check — return early if we already indexed identical content.
			String hash = sha256(content);
			if (repository.findFirstByHash(hash).isPresent()) {
				log.debug("Skipping projection for text {} — duplicate hash {}", idStr, hash);
				return;
			}

			CompressedValue compressed = compressionService.compress(content);
			String language = languageDetector.detect(content);
			var classification = typeDetector.detect(content);

			TextValue value = TextValue.of(
					event.id(),
					content,
					hash,
					compressed,
					language,
					classification.type(),
					classification.programmingLanguage(),
					event.source().type(),
					event.source().name(),
					Instant.now());

			repository.save(value);

			long elapsedMs = (System.nanoTime() - started) / 1_000_000;
			log.info("Indexed text id={} lang={} type={} programmingLanguage={} originalBytes={} compressedBytes={} ratio={} elapsedMs={}",
					idStr, language, classification.type(), classification.programmingLanguage(),
					compressed.originalSize(),
					compressed.data().length,
					String.format("%.3f", compressed.ratio()),
					elapsedMs);
		} catch (CompressionException e) {
			log.error("Compression failed for text id={}", idStr, e);
			failureHandler.handle(event, e);
		} catch (Exception e) {
			log.error("Projection failed for text id={}", idStr, e);
			failureHandler.handle(event, e);
		}
	}

	private static String sha256(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] hashBytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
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

package io.joshuasalcedo.textindex.text;

import io.joshuasalcedo.textindex.valueobject.Source;
import io.joshuasalcedo.textindex.valueobject.TextId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Write-side entry point. Wraps {@link Text#create(String, Source)} in a transaction so the
 * row is committed before {@code TextCreatedEvent} fires on the projector
 * ({@code @TransactionalEventListener(AFTER_COMMIT)}).
 */
@Service
public class TextCommandService {

	private static final Logger log = LoggerFactory.getLogger(TextCommandService.class);

	private final TextRepository repository;

	public TextCommandService(TextRepository repository) {
		this.repository = repository;
	}

	@Transactional
	public TextId create(String value, Source source) {
		Text text = Text.create(value, source);
		Text saved = repository.save(text);
		log.info("Created text id={} hash={} source={}",
				saved.id().asString(), saved.hash(), saved.source().type());
		return saved.id();
	}
}

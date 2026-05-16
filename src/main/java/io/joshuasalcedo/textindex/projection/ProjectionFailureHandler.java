package io.joshuasalcedo.textindex.projection;

import io.joshuasalcedo.textindex.valueobject.TextCreatedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Records projection failures so they can be retried or reconciled.
 * <p>
 * The default implementation logs at ERROR level with structured fields. In production
 * you'd typically:
 * <ul>
 *   <li>Publish the failed event to a Kafka DLQ topic, or</li>
 *   <li>Insert a row into a {@code projection_failures} table for a scheduled retry job</li>
 * </ul>
 * Both options are out of scope for this initial cut — replace this bean with the
 * appropriate implementation when wiring up your messaging infrastructure.
 */
@Component
public class ProjectionFailureHandler {

	private static final Logger log = LoggerFactory.getLogger(ProjectionFailureHandler.class);

	public void handle(TextCreatedEvent event, Throwable cause) {
		log.error("projection_failure id={} contentLength={} cause={}",
				event.id().value(),
				event.value() == null ? -1 : event.value().length(),
				cause.getClass().getSimpleName(),
				cause);
		// TODO: publish to DLQ or persist for retry
	}
}

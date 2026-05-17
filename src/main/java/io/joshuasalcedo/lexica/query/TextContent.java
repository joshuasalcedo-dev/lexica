package io.joshuasalcedo.lexica.query;

import io.joshuasalcedo.lexica.detection.ContentType;
import io.joshuasalcedo.lexica.detection.ProgrammingLanguage;
import io.joshuasalcedo.lexica.valueobject.TextId;

import java.time.Instant;

/**
 * API-facing projection of an indexed text — the raw content plus metadata.
 */
public record TextContent(
		TextId id,
		String content,
		long sizeBytes,
		String language,
		ContentType contentType,
		ProgrammingLanguage programmingLanguage,
		Instant createdAt) {
}

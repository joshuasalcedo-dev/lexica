package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.detection.ContentType;
import io.joshuasalcedo.textindex.detection.ProgrammingLanguage;
import io.joshuasalcedo.textindex.valueobject.TextId;

import java.time.Instant;

/**
 * API-facing projection of an indexed text — the decompressed content plus everything a
 * client typically wants alongside it.
 */
public record TextContent(
		TextId id,
		String content,
		long originalSize,
		long compressedSize,
		String language,
		ContentType contentType,
		ProgrammingLanguage programmingLanguage,
		Instant createdAt) {
}

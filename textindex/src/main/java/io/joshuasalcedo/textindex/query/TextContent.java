package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.id.TextId;

import java.time.Instant;

/**
 * API-facing projection of an indexed text — the decompressed content plus everything a
 * client typically wants alongside it.
 *
 * @param id             the text identifier
 * @param content        the original text, decompressed
 * @param originalSize   length in bytes of {@code content} as UTF-8
 * @param compressedSize length in bytes of the stored compressed payload
 * @param language       ISO 639-1 language code (e.g. "en"), or {@code null} if undetected
 * @param type           detected content type, or {@code null} if undetected
 * @param createdAt      when the text was first indexed
 */
public record TextContent(
		TextId id,
		String content,
		long originalSize,
		long compressedSize,
		String language,
		String type,
		Instant createdAt) {
}

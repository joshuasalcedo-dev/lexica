package io.joshuasalcedo.textindex.text;


import io.joshuasalcedo.textindex.valueobject.Source;

import java.time.Instant;

/**
 * Response shape for command-side reads — only the persisted columns. Use the query API
 * for searchable content and decompressed text.
 */
public record TextSummary(String id, String hash, long sizeBytes, Instant createdAt, Source source) {

	public static TextSummary from(Text text) {
		return new TextSummary(
				text.id().asString(),
				text.hash(),
				text.sizeBytes(),
				text.createdAt(),
				text.source());
	}
}

package io.joshuasalcedo.textindex.compression;

/**
 * Identifies the compression algorithm used for a {@link io.joshuasalcedo.textindex.query.CompressedValue}.
 * <p>
 * Stored alongside compressed bytes so the system can decompress data created by older
 * versions even after the default algorithm changes.
 */
public enum CompressionAlgorithm {
	/** No compression — bytes stored as-is. Useful for very short strings. */
	NONE,
	/** Zstandard, no dictionary. Default. */
	ZSTD,
	/** Zstandard with a trained dictionary. Best ratio for short, similar texts. */
	ZSTD_DICT
}

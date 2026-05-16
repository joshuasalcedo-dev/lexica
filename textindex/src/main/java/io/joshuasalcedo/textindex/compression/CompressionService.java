package io.joshuasalcedo.textindex.compression;

import io.joshuasalcedo.textindex.query.CompressedValue;

/**
 * Domain service for compressing and decompressing text content.
 * <p>
 * Implementations must be thread-safe — a single instance is shared across the application.
 * The returned {@link CompressedValue} embeds the algorithm used, so decompression is
 * self-describing and survives algorithm changes.
 */
public interface CompressionService {

	/**
	 * Compress a UTF-8 string.
	 *
	 * @param plain the text to compress (must not be {@code null})
	 * @return compressed bytes plus the algorithm that produced them
	 * @throws CompressionException if compression fails
	 */
	CompressedValue compress(String plain);

	/**
	 * Decompress a previously compressed value back into a UTF-8 string.
	 *
	 * @param compressed the value returned by a prior call to {@link #compress(String)}
	 * @return the original text
	 * @throws CompressionException if decompression fails or the algorithm is unknown
	 */
	String decompress(CompressedValue compressed);
}

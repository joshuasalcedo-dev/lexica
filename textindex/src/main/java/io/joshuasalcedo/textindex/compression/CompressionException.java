package io.joshuasalcedo.textindex.compression;

/**
 * Thrown when a compression or decompression operation fails.
 * <p>
 * This is a runtime exception so callers in the projection pipeline are not forced to
 * declare it; the projection layer treats it as a non-retryable error and logs it.
 */
public class CompressionException extends RuntimeException {

	public CompressionException(String message) {
		super(message);
	}

	public CompressionException(String message, Throwable cause) {
		super(message, cause);
	}
}

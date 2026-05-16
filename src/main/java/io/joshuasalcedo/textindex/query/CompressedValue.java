package io.joshuasalcedo.textindex.query;

import io.joshuasalcedo.textindex.compression.CompressionAlgorithm;

import java.util.Arrays;
import java.util.Objects;

/**
 * A compressed text payload paired with the algorithm that produced it and the size of
 * the original (uncompressed) bytes.
 * <p>
 * The {@code originalSize} field is required because some algorithms (notably Zstd's
 * one-shot decompression API) need it to allocate the output buffer.
 *
 * @param data         the compressed bytes (may equal the original bytes when {@code algorithm} is {@link CompressionAlgorithm#NONE})
 * @param algorithm    the algorithm that produced {@code data}
 * @param originalSize length in bytes of the input string's UTF-8 encoding
 */
public record CompressedValue(byte[] data, CompressionAlgorithm algorithm, long originalSize) {

	public CompressedValue {
		Objects.requireNonNull(data, "data must not be null");
		Objects.requireNonNull(algorithm, "algorithm must not be null");
		if (originalSize < 0) {
			throw new IllegalArgumentException("originalSize must be non-negative, got " + originalSize);
		}
	}

	/** Compression ratio (compressed / original). 1.0 means no saving; lower is better. */
	public double ratio() {
		return originalSize == 0 ? 1.0 : (double) data.length / originalSize;
	}

	// Records auto-generate equals/hashCode using Object.equals on arrays, which is
	// reference equality. Override for value semantics.

	@Override
	public boolean equals(Object o) {
		if (this == o) return true;
		if (!(o instanceof CompressedValue other)) return false;
		return originalSize == other.originalSize
				&& algorithm == other.algorithm
				&& Arrays.equals(data, other.data);
	}

	@Override
	public int hashCode() {
		int result = Objects.hash(algorithm, originalSize);
		result = 31 * result + Arrays.hashCode(data);
		return result;
	}

	@Override
	public String toString() {
		return "CompressedValue[algorithm=" + algorithm
				+ ", compressedBytes=" + data.length
				+ ", originalSize=" + originalSize
				+ ", ratio=" + String.format("%.3f", ratio()) + "]";
	}
}

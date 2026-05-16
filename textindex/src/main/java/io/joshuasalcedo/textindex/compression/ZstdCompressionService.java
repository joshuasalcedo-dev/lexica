package io.joshuasalcedo.textindex.compression;

import com.github.luben.zstd.Zstd;
import io.joshuasalcedo.textindex.query.CompressedValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * Zstandard-based {@link CompressionService}.
 * <p>
 * For inputs smaller than {@code textindex.compression.min-size-bytes} (default 64) this
 * service stores the bytes uncompressed, because Zstd headers add overhead that exceeds
 * any saving on very short strings.
 * <p>
 * The compression level is configurable via {@code textindex.compression.level} (default 3,
 * which is Zstd's standard balance of ratio and speed). Levels 1–22 are valid.
 * <p>
 * Thread-safe: {@link Zstd} static methods are stateless.
 */
@Service
public class ZstdCompressionService implements CompressionService {

	private static final Logger log = LoggerFactory.getLogger(ZstdCompressionService.class);

	private final int compressionLevel;
	private final int minSizeBytes;

	public ZstdCompressionService(
			@Value("${textindex.compression.level:3}") int compressionLevel,
			@Value("${textindex.compression.min-size-bytes:64}") int minSizeBytes) {
		if (compressionLevel < 1 || compressionLevel > 22) {
			throw new IllegalArgumentException(
					"compression level must be between 1 and 22, got " + compressionLevel);
		}
		if (minSizeBytes < 0) {
			throw new IllegalArgumentException(
					"min-size-bytes must be non-negative, got " + minSizeBytes);
		}
		this.compressionLevel = compressionLevel;
		this.minSizeBytes = minSizeBytes;
		log.info("ZstdCompressionService initialized: level={}, minSizeBytes={}",
				compressionLevel, minSizeBytes);
	}

	@Override
	public CompressedValue compress(String plain) {
		Objects.requireNonNull(plain, "plain text must not be null");
		byte[] raw = plain.getBytes(StandardCharsets.UTF_8);

		if (raw.length < minSizeBytes) {
			return new CompressedValue(raw, CompressionAlgorithm.NONE, raw.length);
		}

		try {
			byte[] compressed = Zstd.compress(raw, compressionLevel);
			if (Zstd.isError(compressed.length)) {
				throw new CompressionException(
						"Zstd compression failed: " + Zstd.getErrorName(compressed.length));
			}
			// Fall back to NONE if compression actually made it bigger (rare but possible
			// for short, high-entropy inputs that slipped past the size threshold).
			if (compressed.length >= raw.length) {
				return new CompressedValue(raw, CompressionAlgorithm.NONE, raw.length);
			}
			return new CompressedValue(compressed, CompressionAlgorithm.ZSTD, raw.length);
		} catch (Exception e) {
			throw new CompressionException("Failed to compress " + raw.length + " bytes", e);
		}
	}

	@Override
	public String decompress(CompressedValue compressed) {
		Objects.requireNonNull(compressed, "compressed value must not be null");
		Objects.requireNonNull(compressed.data(), "compressed data must not be null");
		Objects.requireNonNull(compressed.algorithm(), "algorithm must not be null");

		return switch (compressed.algorithm()) {
			case NONE -> new String(compressed.data(), StandardCharsets.UTF_8);
			case ZSTD -> decompressZstd(compressed);
			case ZSTD_DICT -> throw new CompressionException(
					"ZSTD_DICT decompression not yet implemented");
		};
	}

	private String decompressZstd(CompressedValue compressed) {
		long originalSize = compressed.originalSize();
		if (originalSize <= 0 || originalSize > Integer.MAX_VALUE) {
			throw new CompressionException(
					"Invalid original size for Zstd decompression: " + originalSize);
		}
		try {
			byte[] decompressed = Zstd.decompress(compressed.data(), (int) originalSize);
			if (Zstd.isError(decompressed.length)) {
				throw new CompressionException(
						"Zstd decompression failed: " + Zstd.getErrorName(decompressed.length));
			}
			return new String(decompressed, StandardCharsets.UTF_8);
		} catch (CompressionException e) {
			throw e;
		} catch (Exception e) {
			throw new CompressionException("Failed to decompress " + compressed.data().length + " bytes", e);
		}
	}
}

package io.joshuasalcedo.lexica.security;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

/**
 * Holds the API key the running server expects on every request.
 * <p>
 * Resolution order at startup:
 * <ol>
 *   <li>{@code LEXICA_API_KEY} env var (or {@code lexica.api-key} property) — wins if set.</li>
 *   <li>{@code lexica.api-key-file} on disk — re-used across restarts.</li>
 *   <li>Generate a fresh 32-byte hex key and write it to the file.</li>
 * </ol>
 * Comparison is constant-time so timing attacks can't probe the key.
 */
@Component
public class ApiKeyProvider {

	private static final Logger log = LoggerFactory.getLogger(ApiKeyProvider.class);

	private final String inlineKey;
	private final Path keyFile;
	private byte[] keyBytes;

	public ApiKeyProvider(
			@Value("${lexica.api-key:}") String inlineKey,
			@Value("${lexica.api-key-file:./data/api-key.txt}") String keyFilePath) {
		this.inlineKey = inlineKey;
		this.keyFile = Path.of(keyFilePath);
	}

	@PostConstruct
	void init() throws IOException {
		String key;
		if (inlineKey != null && !inlineKey.isBlank()) {
			key = inlineKey.trim();
			log.info("Using API key from LEXICA_API_KEY (length={})", key.length());
		} else if (Files.exists(keyFile)) {
			key = Files.readString(keyFile).trim();
			log.info("Loaded API key from {}", keyFile.toAbsolutePath());
		} else {
			key = generate();
			if (keyFile.getParent() != null) Files.createDirectories(keyFile.getParent());
			Files.writeString(keyFile, key);
			// Best-effort chmod 600 on POSIX
			try { keyFile.toFile().setReadable(false, false); keyFile.toFile().setReadable(true, true);
				  keyFile.toFile().setWritable(false, false); keyFile.toFile().setWritable(true, true); }
			catch (Exception ignored) {}
			log.warn("Generated new API key at {} — first 8 chars: {}…  (full key in the file)",
					keyFile.toAbsolutePath(), key.substring(0, Math.min(8, key.length())));
		}
		this.keyBytes = key.getBytes();
	}

	public boolean matches(String candidate) {
		if (candidate == null) return false;
		byte[] a = keyBytes;
		byte[] b = candidate.getBytes();
		// MessageDigest.isEqual is constant-time on equal-length inputs.
		if (a.length != b.length) {
			// Still spend the same time so we don't leak length.
			MessageDigest.isEqual(a, a);
			return false;
		}
		return MessageDigest.isEqual(a, b);
	}

	private static String generate() {
		byte[] buf = new byte[32];
		new SecureRandom().nextBytes(buf);
		return HexFormat.of().formatHex(buf);
	}
}

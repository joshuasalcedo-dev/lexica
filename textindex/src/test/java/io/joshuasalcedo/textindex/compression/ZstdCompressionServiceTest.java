package io.joshuasalcedo.textindex.compression;

import io.joshuasalcedo.textindex.query.CompressedValue;
import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ZstdCompressionServiceTest {

	private final ZstdCompressionService service = new ZstdCompressionService(3, 64);

	@Test
	void roundTripsAsciiText() {
		String original = "The quick brown fox jumps over the lazy dog. ".repeat(20);
		CompressedValue compressed = service.compress(original);

		assertThat(compressed.algorithm()).isEqualTo(CompressionAlgorithm.ZSTD);
		assertThat(compressed.data().length).isLessThan(original.length());
		assertThat(service.decompress(compressed)).isEqualTo(original);
	}

	@Test
	void roundTripsUtf8MultiByteCharacters() {
		String original = "日本語のテキスト 🚀 émojis café naïve résumé".repeat(10);
		CompressedValue compressed = service.compress(original);
		assertThat(service.decompress(compressed)).isEqualTo(original);
	}

	@Test
	void shortStringSkipsCompression() {
		String original = "hello";
		CompressedValue compressed = service.compress(original);

		assertThat(compressed.algorithm()).isEqualTo(CompressionAlgorithm.NONE);
		assertThat(compressed.data()).isEqualTo(original.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		assertThat(service.decompress(compressed)).isEqualTo(original);
	}

	@Test
	void emptyStringRoundTrips() {
		CompressedValue compressed = service.compress("");
		assertThat(compressed.algorithm()).isEqualTo(CompressionAlgorithm.NONE);
		assertThat(service.decompress(compressed)).isEmpty();
	}

	@Test
	void largeRepetitiveTextCompressesWell() {
		String original = IntStream.range(0, 1000)
				.mapToObj(i -> "line " + i + ": lorem ipsum dolor sit amet\n")
				.reduce("", String::concat);
		CompressedValue compressed = service.compress(original);
		assertThat(compressed.ratio()).isLessThan(0.2); // expect >80% reduction on repetitive text
		assertThat(service.decompress(compressed)).isEqualTo(original);
	}

	@Test
	void rejectsInvalidCompressionLevel() {
		assertThatThrownBy(() -> new ZstdCompressionService(0, 64))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new ZstdCompressionService(23, 64))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsNullInput() {
		assertThatThrownBy(() -> service.compress(null))
				.isInstanceOf(NullPointerException.class);
		assertThatThrownBy(() -> service.decompress(null))
				.isInstanceOf(NullPointerException.class);
	}
}

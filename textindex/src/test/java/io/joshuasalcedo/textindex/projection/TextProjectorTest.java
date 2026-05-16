package io.joshuasalcedo.textindex.projection;

import io.joshuasalcedo.textindex.compression.CompressionAlgorithm;
import io.joshuasalcedo.textindex.compression.CompressionException;
import io.joshuasalcedo.textindex.compression.CompressionService;
import io.joshuasalcedo.textindex.detection.ContentType;
import io.joshuasalcedo.textindex.detection.ContentTypeDetectionService;
import io.joshuasalcedo.textindex.detection.LanguageDetectionService;
import io.joshuasalcedo.textindex.id.TextCreatedEvent;
import io.joshuasalcedo.textindex.id.TextId;
import io.joshuasalcedo.textindex.query.CompressedValue;
import io.joshuasalcedo.textindex.query.TextValue;
import io.joshuasalcedo.textindex.query.TextValueRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TextProjectorTest {

	@Mock CompressionService compressionService;
	@Mock LanguageDetectionService languageDetector;
	@Mock ContentTypeDetectionService typeDetector;
	@Mock TextValueRepository repository;
	@Mock ProjectionFailureHandler failureHandler;

	@InjectMocks TextProjector projector;

	private TextCreatedEvent event;
	private TextId id;

	@BeforeEach
	void setup() {
		id = new TextId(UUID.randomUUID());
		event = new TextCreatedEvent(id, "Hello world, this is some test content.");
	}

	@Test
	void indexesNewText() {
		when(repository.findFirstByHash(any())).thenReturn(Optional.empty());
		when(compressionService.compress(any())).thenReturn(
				new CompressedValue(new byte[]{1, 2, 3}, CompressionAlgorithm.ZSTD, 39));
		when(languageDetector.detect(any())).thenReturn("en");
		when(typeDetector.detect(any())).thenReturn(ContentType.PROSE);

		projector.on(event);

		ArgumentCaptor<TextValue> captor = ArgumentCaptor.forClass(TextValue.class);
		verify(repository).save(captor.capture());
		TextValue saved = captor.getValue();

		assertThat(saved.getId()).isEqualTo(id.value().toString());
		assertThat(saved.getLanguage()).isEqualTo("en");
		assertThat(saved.getType()).isEqualTo("PROSE");
		assertThat(saved.getHash()).isNotBlank();
		assertThat(saved.getCompressionAlgorithm()).isEqualTo(CompressionAlgorithm.ZSTD);
	}

	@Test
	void skipsDuplicateContent() {
		when(repository.findFirstByHash(any())).thenReturn(Optional.of(new TextValue()));

		projector.on(event);

		verify(repository, never()).save(any());
		verify(compressionService, never()).compress(any());
	}

	@Test
	void delegatesCompressionFailureToHandler() {
		when(repository.findFirstByHash(any())).thenReturn(Optional.empty());
		CompressionException boom = new CompressionException("boom");
		when(compressionService.compress(any())).thenThrow(boom);

		projector.on(event);

		verify(failureHandler).handle(event, boom);
		verify(repository, never()).save(any());
	}
}

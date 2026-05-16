package io.joshuasalcedo.textindex.detection;

import com.github.pemistahl.lingua.api.Language;
import com.github.pemistahl.lingua.api.LanguageDetector;
import com.github.pemistahl.lingua.api.LanguageDetectorBuilder;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Detects the language of a text using Lingua.
 * <p>
 * The detector is built once at startup (model loading takes a few hundred ms) and reused
 * across requests. Lingua is thread-safe.
 * <p>
 * For very short inputs (under 10 chars) detection is unreliable, so we return
 * {@code "und"} (ISO 639-2 "undetermined") rather than guessing.
 */
@Service
public class LanguageDetectionService {

	private static final Logger log = LoggerFactory.getLogger(LanguageDetectionService.class);
	private static final int MIN_LENGTH = 10;
	private static final String UNDETERMINED = "und";

	private LanguageDetector detector;

	@PostConstruct
	void init() {
		long start = System.currentTimeMillis();
		// allSpokenLanguages excludes constructed/dead languages — adjust to your use case.
		this.detector = LanguageDetectorBuilder.fromAllSpokenLanguages().build();
		log.info("Lingua language detector ready in {} ms", System.currentTimeMillis() - start);
	}

	/**
	 * @return ISO 639-1 lowercase code (e.g. "en", "fr") or {@code "und"} if undetectable
	 */
	public String detect(String text) {
		if (text == null || text.strip().length() < MIN_LENGTH) {
			return UNDETERMINED;
		}
		Language lang = detector.detectLanguageOf(text);
		if (lang == Language.UNKNOWN) {
			return UNDETERMINED;
		}
		String iso = lang.getIsoCode639_1().toString().toLowerCase();
		return iso.isEmpty() ? UNDETERMINED : iso;
	}
}

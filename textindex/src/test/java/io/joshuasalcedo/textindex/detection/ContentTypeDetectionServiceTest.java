package io.joshuasalcedo.textindex.detection;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ContentTypeDetectionServiceTest {

	private final ContentTypeDetectionService service = new ContentTypeDetectionService();

	@Test
	void detectsJson() {
		String json = "{\"name\": \"test\", \"values\": [1, 2, 3]}";
		assertThat(service.detect(json)).isEqualTo(ContentType.STRUCTURED);
	}

	@Test
	void detectsCode() {
		String java = """
				public class Foo {
				    private final String bar;
				    public Foo(String bar) { this.bar = bar; }
				}
				""";
		assertThat(service.detect(java)).isEqualTo(ContentType.CODE);
	}

	@Test
	void detectsMarkdown() {
		String md = "# Heading\n\nSome text with **bold**.\n\n- item one\n- item two";
		assertThat(service.detect(md)).isEqualTo(ContentType.MARKDOWN);
	}

	@Test
	void detectsLog() {
		String log = "2026-01-15T10:23:45 INFO Starting up\n2026-01-15T10:23:46 ERROR Failed";
		assertThat(service.detect(log)).isEqualTo(ContentType.LOG);
	}

	@Test
	void detectsProse() {
		String prose = "The cat sat on the mat. It was a warm afternoon and she felt content.";
		assertThat(service.detect(prose)).isEqualTo(ContentType.PROSE);
	}

	@Test
	void handlesNullAndBlank() {
		assertThat(service.detect(null)).isEqualTo(ContentType.UNKNOWN);
		assertThat(service.detect("")).isEqualTo(ContentType.UNKNOWN);
		assertThat(service.detect("   ")).isEqualTo(ContentType.UNKNOWN);
	}
}

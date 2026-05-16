package io.joshuasalcedo.textindex.detection;

public record ContentClassification(ContentType type, ProgrammingLanguage programmingLanguage) {

	public static ContentClassification of(ContentType type) {
		return new ContentClassification(type, ProgrammingLanguage.NONE);
	}

	public static ContentClassification code(ProgrammingLanguage language) {
		return new ContentClassification(ContentType.SOURCE_CODE, language);
	}
}

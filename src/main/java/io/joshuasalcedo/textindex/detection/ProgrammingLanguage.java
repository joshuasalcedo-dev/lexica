package io.joshuasalcedo.textindex.detection;

/**
 * Detected programming language for {@link ContentType#SOURCE_CODE}. {@link #UNKNOWN}
 * means "looked like code but didn't match any signature confidently"; {@link #NONE}
 * means "not source code".
 */
public enum ProgrammingLanguage {
	NONE,
	JAVA,
	KOTLIN,
	PYTHON,
	JAVASCRIPT,
	TYPESCRIPT,
	GO,
	RUST,
	C,
	CPP,
	CSHARP,
	RUBY,
	PHP,
	SWIFT,
	SHELL,
	SQL,
	UNKNOWN
}

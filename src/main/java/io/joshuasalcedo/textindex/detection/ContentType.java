package io.joshuasalcedo.textindex.detection;

/**
 * High-level content classification — coarser than MIME, richer than "text/blob".
 * Persisted as the enum name to Elasticsearch, so new values must remain
 * backward-compatible.
 */
public enum ContentType {
	/** Natural-language prose (English, French, etc. — see {@code language} field). */
	NATURAL_LANGUAGE,
	/** Source code in some programming language ({@link ProgrammingLanguage}). */
	SOURCE_CODE,
	/** JSON document. */
	JSON,
	/** XML document. */
	XML,
	/** HTML markup. */
	HTML,
	/** YAML document. */
	YAML,
	/** Comma- or tab-separated rows. */
	CSV,
	/** Markdown. */
	MARKDOWN,
	/** Log lines with leading timestamps. */
	LOG,
	/** A single URL or list of URLs. */
	URL,
	/** A single email address. */
	EMAIL,
	/** Base64-encoded blob. */
	BASE64,
	/** Hex-encoded blob. */
	HEX,
	/** Binary / non-printable payload (likely a blob pasted as text). */
	BINARY,
	/** Empty or whitespace-only. */
	EMPTY,
	/** Unable to classify. */
	UNKNOWN
}

package io.joshuasalcedo.textindex.detection;

/**
 * High-level content categories. Coarser than MIME type — what a search facet wants.
 * Extend as your corpus demands; new values must remain backward-compatible since the
 * enum name is persisted to Elasticsearch.
 */
public enum ContentType {
	/** Natural-language prose. */
	PROSE,
	/** Source code (any language). */
	CODE,
	/** Structured data: JSON, XML, YAML, etc. */
	STRUCTURED,
	/** Markdown or other lightweight markup. */
	MARKDOWN,
	/** Plain key/value or log-style lines. */
	LOG,
	/** Unable to classify. */
	UNKNOWN
}

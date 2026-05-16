package io.joshuasalcedo.textindex.valueobject;

/**
 * Where a text originated. {@link Source#name()} carries the optional human-readable
 * label (filename, URL, etc.) — keep this enum small and stable.
 */
public enum SourceType {
	FILE,
	CLIPBOARD,
	URL,
	API,
	MANUAL
}

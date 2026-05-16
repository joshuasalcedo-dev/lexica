package io.joshuasalcedo.textindex.valueobject;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;

/**
 * Origin of a text. {@code type} is required; {@code name} is an optional label
 * (filename for FILE, URL for URL, etc.).
 */
@Embeddable
public record Source(
		@Enumerated(EnumType.STRING) SourceType type,
		String name) {

	public Source {
		if (type == null) {
			throw new IllegalArgumentException("source type must not be null");
		}
	}

	public static Source of(SourceType type) {
		return new Source(type, null);
	}

	public static Source of(SourceType type, String name) {
		return new Source(type, name);
	}
}

package io.joshuasalcedo.textindex.query;

public record GraphEdge(String source, String target, EdgeType type, Double weight) {

	public enum EdgeType {
		HAS_SOURCE,
		IN_LANGUAGE,
		CONTAINS_TERM,
		CONTAINS_SHINGLE,
		HAS_CONTENT_TYPE,
		WRITTEN_IN
	}

	public static GraphEdge of(String source, String target, EdgeType type) {
		return new GraphEdge(source, target, type, null);
	}

	public static GraphEdge of(String source, String target, EdgeType type, double weight) {
		return new GraphEdge(source, target, type, weight);
	}
}

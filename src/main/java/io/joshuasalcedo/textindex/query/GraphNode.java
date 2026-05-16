package io.joshuasalcedo.textindex.query;

/**
 * Node in the text-index graph. {@code id} is namespaced by {@link #type} so different
 * node kinds never collide: {@code "text:<uuid>"}, {@code "source:FILE"},
 * {@code "language:en"}, {@code "term:hello"}, {@code "shingle:hello world"}.
 */
public record GraphNode(String id, NodeType type, String label, Long weight) {

	public enum NodeType { TEXT, SOURCE, LANGUAGE, TERM, SHINGLE, CONTENT_TYPE, PROGRAMMING_LANGUAGE }

	public static GraphNode text(String textId) {
		return new GraphNode("text:" + textId, NodeType.TEXT, textId, null);
	}

	public static GraphNode source(String sourceType, String sourceName) {
		String label = sourceName == null || sourceName.isBlank() ? sourceType : sourceType + ":" + sourceName;
		return new GraphNode("source:" + label, NodeType.SOURCE, label, null);
	}

	public static GraphNode language(String code) {
		return new GraphNode("language:" + code, NodeType.LANGUAGE, code, null);
	}

	public static GraphNode term(String term, long weight) {
		return new GraphNode("term:" + term, NodeType.TERM, term, weight);
	}

	public static GraphNode shingle(String shingle, long weight) {
		return new GraphNode("shingle:" + shingle, NodeType.SHINGLE, shingle, weight);
	}

	public static GraphNode contentType(String name) {
		return new GraphNode("kind:" + name, NodeType.CONTENT_TYPE, name, null);
	}

	public static GraphNode programmingLanguage(String name) {
		return new GraphNode("plang:" + name, NodeType.PROGRAMMING_LANGUAGE, name, null);
	}
}

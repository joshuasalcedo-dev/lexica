package io.joshuasalcedo.textindex.detection;

import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/**
 * Heuristic classifier for {@link ContentType}.
 * <p>
 * Cheap and good enough for indexing facets — runs in microseconds. For higher-fidelity
 * detection swap in an ML model (e.g. guesslang via a Go sidecar) behind the same
 * interface.
 */
@Service
public class ContentTypeDetectionService {

	// Pre-compiled patterns avoid per-call regex allocation.
	private static final Pattern JSON_START = Pattern.compile("^\\s*[\\[{]");
	private static final Pattern XML_START = Pattern.compile("^\\s*<\\?xml|^\\s*<[a-zA-Z]");
	private static final Pattern YAML_DOC = Pattern.compile("(?m)^---\\s*$|(?m)^[a-zA-Z_][\\w-]*:\\s+\\S");
	private static final Pattern CODE_HINTS = Pattern.compile(
			"\\b(function|class|public|private|def|import|package|return|const|let|var)\\b" +
					"|=>|::|->|\\{\\s*\\n|;\\s*$",
			Pattern.MULTILINE);
	private static final Pattern MARKDOWN_HINTS = Pattern.compile(
			"(?m)^#{1,6}\\s+\\S|^\\s*[-*]\\s+\\S|^\\s*\\d+\\.\\s+\\S|```");
	private static final Pattern LOG_LINE = Pattern.compile(
			"(?m)^\\[?\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}");

	public ContentType detect(String text) {
		if (text == null || text.isBlank()) {
			return ContentType.UNKNOWN;
		}
		String sample = text.length() > 4096 ? text.substring(0, 4096) : text;

		if (JSON_START.matcher(sample).find() && looksBalanced(sample, '{', '}') || looksBalanced(sample, '[', ']')) {
			if (sample.contains("\"") || sample.contains(":")) return ContentType.STRUCTURED;
		}
		if (XML_START.matcher(sample).find() && sample.contains("</")) {
			return ContentType.STRUCTURED;
		}
		if (LOG_LINE.matcher(sample).find()) {
			return ContentType.LOG;
		}
		if (MARKDOWN_HINTS.matcher(sample).find()) {
			return ContentType.MARKDOWN;
		}
		if (CODE_HINTS.matcher(sample).find()) {
			return ContentType.CODE;
		}
		if (YAML_DOC.matcher(sample).find()) {
			return ContentType.STRUCTURED;
		}
		return ContentType.PROSE;
	}

	private boolean looksBalanced(String s, char open, char close) {
		int depth = 0;
		boolean inString = false;
		char prev = 0;
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '"' && prev != '\\') inString = !inString;
			if (inString) { prev = c; continue; }
			if (c == open) depth++;
			else if (c == close) {
				depth--;
				if (depth < 0) return false;
			}
			prev = c;
		}
		return depth >= 0;
	}
}

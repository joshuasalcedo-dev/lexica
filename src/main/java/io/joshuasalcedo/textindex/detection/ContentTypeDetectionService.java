package io.joshuasalcedo.textindex.detection;

import org.springframework.stereotype.Service;

import java.util.EnumMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Heuristic classifier. Cheap (microseconds) and good enough for facets; swap in a real
 * model later behind the same interface.
 * <p>
 * Decision order (first match wins): EMPTY → BINARY → BASE64/HEX → URL/EMAIL → structured
 * formats (JSON, XML/HTML, YAML, CSV) → MARKDOWN → LOG → SOURCE_CODE → NATURAL_LANGUAGE.
 * If nothing fits we fall back to {@link ContentType#UNKNOWN}.
 */
@Service
public class ContentTypeDetectionService {

	private static final int SAMPLE = 8192;

	private static final Pattern JSON_START = Pattern.compile("^\\s*[\\[{]");
	private static final Pattern XML_DECL = Pattern.compile("^\\s*<\\?xml", Pattern.CASE_INSENSITIVE);
	private static final Pattern HTML_HINT = Pattern.compile(
			"<!doctype\\s+html|<html\\b|<head\\b|<body\\b|<div\\b|<script\\b",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern XML_TAG = Pattern.compile("^\\s*<[a-zA-Z]");
	private static final Pattern YAML_DOC = Pattern.compile("(?m)^---\\s*$|(?m)^[a-zA-Z_][\\w-]*:\\s+\\S");
	private static final Pattern MARKDOWN_HINTS = Pattern.compile(
			"(?m)^#{1,6}\\s+\\S|^\\s*[-*]\\s+\\S|^\\s*\\d+\\.\\s+\\S|```");
	private static final Pattern LOG_LINE = Pattern.compile(
			"(?m)^\\[?\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}:\\d{2}|" +
					"(?m)^\\s*(TRACE|DEBUG|INFO|WARN|WARNING|ERROR|FATAL)\\b");
	private static final Pattern URL_ONLY = Pattern.compile(
			"^\\s*https?://\\S+(\\s+https?://\\S+)*\\s*$");
	private static final Pattern EMAIL_ONLY = Pattern.compile(
			"^\\s*[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}\\s*$");
	private static final Pattern BASE64 = Pattern.compile("^[A-Za-z0-9+/=\\r\\n]+$");
	private static final Pattern HEX = Pattern.compile("^[0-9a-fA-F\\s]+$");
	private static final Pattern CSV_LINE = Pattern.compile("(?m)^[^,\\n]+(,[^,\\n]+){2,}\\s*$");

	public ContentClassification detect(String text) {
		if (text == null || text.isBlank()) return ContentClassification.of(ContentType.EMPTY);

		String sample = text.length() > SAMPLE ? text.substring(0, SAMPLE) : text;
		String trimmed = sample.strip();

		if (looksBinary(sample)) return ContentClassification.of(ContentType.BINARY);

		if (URL_ONLY.matcher(trimmed).matches()) return ContentClassification.of(ContentType.URL);
		if (EMAIL_ONLY.matcher(trimmed).matches()) return ContentClassification.of(ContentType.EMAIL);

		if (trimmed.length() >= 24 && HEX.matcher(trimmed).matches() && stripWhitespace(trimmed).length() % 2 == 0) {
			return ContentClassification.of(ContentType.HEX);
		}
		if (trimmed.length() >= 32 && BASE64.matcher(trimmed).matches() && stripWhitespace(trimmed).length() % 4 == 0) {
			return ContentClassification.of(ContentType.BASE64);
		}

		if (JSON_START.matcher(sample).find() && (looksBalanced(sample, '{', '}') && looksBalanced(sample, '[', ']'))
				&& (sample.contains("\"") || sample.contains(":"))) {
			return ContentClassification.of(ContentType.JSON);
		}
		if (XML_DECL.matcher(sample).find() || (HTML_HINT.matcher(sample).find())) {
			return ContentClassification.of(HTML_HINT.matcher(sample).find() ? ContentType.HTML : ContentType.XML);
		}
		if (XML_TAG.matcher(sample).find() && sample.contains("</")) {
			return ContentClassification.of(ContentType.XML);
		}
		if (CSV_LINE.matcher(sample).find()) return ContentClassification.of(ContentType.CSV);
		if (YAML_DOC.matcher(sample).find()) return ContentClassification.of(ContentType.YAML);
		if (MARKDOWN_HINTS.matcher(sample).find()) return ContentClassification.of(ContentType.MARKDOWN);
		if (LOG_LINE.matcher(sample).find()) return ContentClassification.of(ContentType.LOG);

		ProgrammingLanguage lang = detectProgrammingLanguage(sample);
		if (lang != ProgrammingLanguage.NONE) return ContentClassification.code(lang);

		if (looksLikeProse(sample)) return ContentClassification.of(ContentType.NATURAL_LANGUAGE);
		return ContentClassification.of(ContentType.UNKNOWN);
	}

	private boolean looksBinary(String s) {
		int nonPrintable = 0;
		int max = Math.min(s.length(), 1024);
		for (int i = 0; i < max; i++) {
			char c = s.charAt(i);
			if (c == 0) return true;
			if (c < 0x20 && c != '\t' && c != '\n' && c != '\r') nonPrintable++;
		}
		return nonPrintable > max / 20;
	}

	private boolean looksLikeProse(String s) {
		int letters = 0, total = 0, spaces = 0;
		int max = Math.min(s.length(), 2048);
		for (int i = 0; i < max; i++) {
			char c = s.charAt(i);
			total++;
			if (Character.isLetter(c)) letters++;
			else if (Character.isWhitespace(c)) spaces++;
		}
		if (total == 0) return false;
		double letterRatio = (double) letters / total;
		double spaceRatio = (double) spaces / total;
		return letterRatio > 0.6 && spaceRatio > 0.08 && spaceRatio < 0.3;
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

	private String stripWhitespace(String s) {
		StringBuilder sb = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (!Character.isWhitespace(c)) sb.append(c);
		}
		return sb.toString();
	}

	private ProgrammingLanguage detectProgrammingLanguage(String s) {
		Map<ProgrammingLanguage, Integer> scores = new EnumMap<>(ProgrammingLanguage.class);

		add(scores, ProgrammingLanguage.JAVA, count(s, JAVA_HINTS));
		add(scores, ProgrammingLanguage.KOTLIN, count(s, KOTLIN_HINTS));
		add(scores, ProgrammingLanguage.PYTHON, count(s, PYTHON_HINTS));
		add(scores, ProgrammingLanguage.TYPESCRIPT, count(s, TYPESCRIPT_HINTS));
		add(scores, ProgrammingLanguage.JAVASCRIPT, count(s, JAVASCRIPT_HINTS));
		add(scores, ProgrammingLanguage.GO, count(s, GO_HINTS));
		add(scores, ProgrammingLanguage.RUST, count(s, RUST_HINTS));
		add(scores, ProgrammingLanguage.CPP, count(s, CPP_HINTS));
		add(scores, ProgrammingLanguage.C, count(s, C_HINTS));
		add(scores, ProgrammingLanguage.CSHARP, count(s, CSHARP_HINTS));
		add(scores, ProgrammingLanguage.RUBY, count(s, RUBY_HINTS));
		add(scores, ProgrammingLanguage.PHP, count(s, PHP_HINTS));
		add(scores, ProgrammingLanguage.SWIFT, count(s, SWIFT_HINTS));
		add(scores, ProgrammingLanguage.SHELL, count(s, SHELL_HINTS));
		add(scores, ProgrammingLanguage.SQL, count(s, SQL_HINTS));

		ProgrammingLanguage best = ProgrammingLanguage.NONE;
		int bestScore = 0;
		for (var e : scores.entrySet()) {
			if (e.getValue() > bestScore) {
				bestScore = e.getValue();
				best = e.getKey();
			}
		}
		if (bestScore >= 2) return best;

		// Generic "looks like code" fallback — symbols density.
		if (looksLikeCode(s)) return ProgrammingLanguage.UNKNOWN;
		return ProgrammingLanguage.NONE;
	}

	private static void add(Map<ProgrammingLanguage, Integer> m, ProgrammingLanguage l, int n) {
		if (n > 0) m.merge(l, n, Integer::sum);
	}

	private static int count(String s, Pattern p) {
		var m = p.matcher(s);
		int n = 0;
		while (m.find()) n++;
		return n;
	}

	private boolean looksLikeCode(String s) {
		int symbols = 0, total = 0;
		int max = Math.min(s.length(), 2048);
		for (int i = 0; i < max; i++) {
			char c = s.charAt(i);
			total++;
			if ("{};()<>=[]+/*-&|".indexOf(c) >= 0) symbols++;
		}
		return total > 40 && (double) symbols / total > 0.05;
	}

	// --- per-language signature patterns ----------------------------------
	// Weighted by giving high-signal tokens their own occurrences. Multi-match patterns
	// accumulate via count(), so frequent idioms outscore one-offs.

	private static final Pattern JAVA_HINTS = Pattern.compile(
			"\\b(public\\s+(class|interface|enum|record)|System\\.out\\.println|import\\s+java\\.|@Override|new\\s+\\w+\\s*\\()\\b");
	private static final Pattern KOTLIN_HINTS = Pattern.compile(
			"\\b(fun\\s+\\w+\\s*\\(|val\\s+\\w+\\s*[:=]|var\\s+\\w+\\s*[:=]|companion\\s+object|suspend\\s+fun)\\b");
	private static final Pattern PYTHON_HINTS = Pattern.compile(
			"(?m)^\\s*(def\\s+\\w+\\s*\\(|class\\s+\\w+\\s*[:(]|import\\s+\\w+|from\\s+\\w+\\s+import|print\\s*\\(|if\\s+__name__\\s*==\\s*[\"']__main__[\"'])");
	private static final Pattern TYPESCRIPT_HINTS = Pattern.compile(
			"\\b(interface\\s+\\w+|type\\s+\\w+\\s*=|:\\s*(string|number|boolean|any|void)\\b|as\\s+const|export\\s+(default|interface|type))");
	private static final Pattern JAVASCRIPT_HINTS = Pattern.compile(
			"\\b(function\\s+\\w+\\s*\\(|const\\s+\\w+\\s*=|let\\s+\\w+\\s*=|console\\.log|=>\\s*\\{|require\\s*\\(|module\\.exports)\\b");
	private static final Pattern GO_HINTS = Pattern.compile(
			"(?m)^(package\\s+\\w+|func\\s+\\w+\\s*\\(|import\\s*\\()|:=|fmt\\.(Println|Printf)");
	private static final Pattern RUST_HINTS = Pattern.compile(
			"\\b(fn\\s+\\w+\\s*\\(|let\\s+mut\\s+\\w+|impl\\s+\\w+|use\\s+\\w+::|println!\\(|::<)");
	private static final Pattern CPP_HINTS = Pattern.compile(
			"#include\\s*<(iostream|vector|string)|std::|using\\s+namespace\\s+std|cout\\s*<<|template\\s*<");
	private static final Pattern C_HINTS = Pattern.compile(
			"#include\\s*<(stdio|stdlib|string)\\.h>|int\\s+main\\s*\\(|printf\\s*\\(");
	private static final Pattern CSHARP_HINTS = Pattern.compile(
			"\\b(using\\s+System|namespace\\s+\\w+|public\\s+(class|interface)|Console\\.WriteLine|var\\s+\\w+\\s*=)");
	private static final Pattern RUBY_HINTS = Pattern.compile(
			"(?m)^\\s*(def\\s+\\w+|class\\s+\\w+|module\\s+\\w+|require\\s+['\"]|puts\\s+)|\\bend\\b");
	private static final Pattern PHP_HINTS = Pattern.compile(
			"<\\?php|\\$[a-zA-Z_]\\w*\\s*=|echo\\s+|->\\s*\\w+\\(");
	private static final Pattern SWIFT_HINTS = Pattern.compile(
			"\\b(func\\s+\\w+\\s*\\(|let\\s+\\w+\\s*[:=]|var\\s+\\w+\\s*[:=]|import\\s+(Foundation|UIKit|SwiftUI))\\b");
	private static final Pattern SHELL_HINTS = Pattern.compile(
			"^#!/(bin|usr/bin)/(ba|z|)sh|\\$\\{?\\w+\\}?|\\becho\\s+|\\bif\\s+\\[\\s+|\\bfi\\b|\\bdone\\b");
	private static final Pattern SQL_HINTS = Pattern.compile(
			"\\b(SELECT\\s+.+\\s+FROM|INSERT\\s+INTO|UPDATE\\s+\\w+\\s+SET|DELETE\\s+FROM|CREATE\\s+(TABLE|INDEX|VIEW)|JOIN\\s+\\w+\\s+ON)\\b",
			Pattern.CASE_INSENSITIVE);
}

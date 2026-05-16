package io.joshuasalcedo.textindex.suggestion;

/**
 * Client-sent payload on the suggestion socket.
 *
 * @param prefix what the user has typed so far (the last word is the anchor)
 * @param source where they're typing (optional context hint; e.g. "vscode", "browser")
 * @param limit  max suggestions to return; defaults applied server-side
 */
public record SuggestionRequest(String prefix, String source, Integer limit) {}

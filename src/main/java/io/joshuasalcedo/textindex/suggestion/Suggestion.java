package io.joshuasalcedo.textindex.suggestion;

/**
 * @param text  the suggested continuation (one or two words)
 * @param count how often this continuation has been observed in the corpus
 */
public record Suggestion(String text, long count) {}

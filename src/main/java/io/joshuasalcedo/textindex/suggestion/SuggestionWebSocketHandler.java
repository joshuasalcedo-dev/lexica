package io.joshuasalcedo.textindex.suggestion;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;

/**
 * Suggestion socket. Clients send JSON {@code {"prefix":"hello wo","source":"vscode","limit":5}}
 * and receive JSON {@code {"suggestions":[{"text":"world","count":12}, ...]}}.
 * Use this to drive a typing-completion UI; one round-trip per keystroke is fine —
 * everything is in-process aside from a single ES aggregation.
 */
@Component
public class SuggestionWebSocketHandler extends TextWebSocketHandler {

	private static final Logger log = LoggerFactory.getLogger(SuggestionWebSocketHandler.class);

	private final SuggestionService suggestionService;
	private final JsonMapper jsonMapper;

	public SuggestionWebSocketHandler(SuggestionService suggestionService, JsonMapper jsonMapper) {
		this.suggestionService = suggestionService;
		this.jsonMapper = jsonMapper;
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		String payload = message.getPayload();
		try {
			SuggestionRequest request = jsonMapper.readValue(payload, SuggestionRequest.class);
			List<Suggestion> suggestions = suggestionService.suggest(
					request.prefix(), request.source(), request.limit());
			send(session, jsonMapper.writeValueAsString(new Response(suggestions)));
		} catch (Exception e) {
			log.warn("Failed to handle suggestion request: {}", payload, e);
			send(session, "{\"error\":\"" + safe(e.getMessage()) + "\"}");
		}
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		log.info("Suggestion WS connected: session={}", session.getId());
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		log.info("Suggestion WS closed: session={} status={}", session.getId(), status);
	}

	private void send(WebSocketSession session, String text) {
		try {
			session.sendMessage(new TextMessage(text));
		} catch (IOException e) {
			log.warn("Failed to send response on session {}", session.getId(), e);
		}
	}

	private static String safe(String s) {
		return s == null ? "" : s.replace("\"", "'");
	}

	private record Response(List<Suggestion> suggestions) {}
}

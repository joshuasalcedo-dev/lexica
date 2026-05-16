package io.joshuasalcedo.textindex.clipboard;

import io.joshuasalcedo.textindex.suggestion.SuggestionWebSocketHandler;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the WebSocket endpoints. Origins are unrestricted to match the global CORS
 * config; tighten via {@code setAllowedOrigins} if needed.
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

	private final ClipboardWebSocketHandler clipboardHandler;
	private final SuggestionWebSocketHandler suggestionHandler;

	public WebSocketConfig(
			ClipboardWebSocketHandler clipboardHandler,
			SuggestionWebSocketHandler suggestionHandler) {
		this.clipboardHandler = clipboardHandler;
		this.suggestionHandler = suggestionHandler;
	}

	@Override
	public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
		registry.addHandler(clipboardHandler, "/ws/clipboard")
				.setAllowedOriginPatterns("*");
		registry.addHandler(suggestionHandler, "/ws/suggest")
				.setAllowedOriginPatterns("*");
	}
}

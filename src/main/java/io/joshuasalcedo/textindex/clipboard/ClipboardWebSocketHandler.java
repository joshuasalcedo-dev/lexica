package io.joshuasalcedo.textindex.clipboard;

import io.joshuasalcedo.textindex.text.TextCommandService;
import io.joshuasalcedo.textindex.valueobject.Source;
import io.joshuasalcedo.textindex.valueobject.SourceType;
import io.joshuasalcedo.textindex.valueobject.TextId;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.io.IOException;
import java.net.URI;

/**
 * Treats every incoming WebSocket text frame as a clipboard event. The payload string
 * becomes a new Text with {@link SourceType#CLIPBOARD}. The session's remote address (host)
 * is recorded as the source name so multiple devices remain distinguishable.
 * <p>
 * Outbound: on success the server sends back the new text id; on failure it sends an
 * error frame prefixed with {@code error:}.
 */
@Component
public class ClipboardWebSocketHandler extends TextWebSocketHandler {

	private static final Logger log = LoggerFactory.getLogger(ClipboardWebSocketHandler.class);

	private final TextCommandService commandService;

	public ClipboardWebSocketHandler(TextCommandService commandService) {
		this.commandService = commandService;
	}

	@Override
	protected void handleTextMessage(WebSocketSession session, TextMessage message) {
		String payload = message.getPayload();
		if (payload.isBlank()) {
			send(session, "error: empty payload");
			return;
		}
		try {
			Source source = Source.of(SourceType.CLIPBOARD, deviceLabel(session));
			TextId id = commandService.create(payload, source);
			send(session, "ok:" + id.asString());
		} catch (Exception e) {
			log.warn("Failed to persist clipboard event from session {}", session.getId(), e);
			send(session, "error: " + e.getMessage());
		}
	}

	@Override
	public void afterConnectionEstablished(WebSocketSession session) {
		log.info("Clipboard WS connected: session={} remote={}",
				session.getId(), session.getRemoteAddress());
	}

	@Override
	public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
		log.info("Clipboard WS closed: session={} status={}", session.getId(), status);
	}

	private String deviceLabel(WebSocketSession session) {
		URI uri = session.getUri();
		String device = uri == null ? null : firstQueryParam(uri.getQuery(), "device");
		if (device != null && !device.isBlank()) return device;
		var remote = session.getRemoteAddress();
		return remote == null ? null : remote.getHostString();
	}

	private static String firstQueryParam(String query, String key) {
		if (query == null) return null;
		for (String part : query.split("&")) {
			int eq = part.indexOf('=');
			if (eq > 0 && key.equals(part.substring(0, eq))) {
				return part.substring(eq + 1);
			}
		}
		return null;
	}

	private void send(WebSocketSession session, String text) {
		try {
			session.sendMessage(new TextMessage(text));
		} catch (IOException e) {
			log.warn("Failed to send response on session {}", session.getId(), e);
		}
	}
}

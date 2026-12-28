package edu.netwatch.websocket;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * Keeps the open operator WebSocket sessions and pushes one JSON text message per event.
 *
 * <p>Sessions live only in this instance's memory. Sends to a single session are serialized
 * because {@link WebSocketSession#sendMessage} is not safe for concurrent calls. Closed or
 * failing sessions are removed from the set.
 */
@Component
public class EventsWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(EventsWebSocketHandler.class);

    private final Set<WebSocketSession> sessions = ConcurrentHashMap.newKeySet();

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        sessions.add(session);
        log.info("Live events WebSocket connected: sessionId={} openSessions={}",
                session.getId(), sessions.size());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        // The server only pushes events; client messages are ignored.
        log.debug("Ignoring incoming WebSocket message on session {}", session.getId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        if (sessions.remove(session)) {
            log.info("Live events WebSocket closed: sessionId={} status={} openSessions={}",
                    session.getId(), status, sessions.size());
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        sessions.remove(session);
        log.debug("Live events WebSocket transport error on session {}: {}",
                session.getId(), exception.getMessage());
        closeQuietly(session);
    }

    /**
     * Sends one JSON message to every open session. A failing session is removed (and closed)
     * without preventing delivery to the others.
     */
    public void broadcast(String json) {
        for (WebSocketSession session : sessions) {
            synchronized (session) {
                if (!session.isOpen()) {
                    sessions.remove(session);
                    continue;
                }
                try {
                    session.sendMessage(new TextMessage(json));
                } catch (IOException | RuntimeException ex) {
                    sessions.remove(session);
                    log.warn("Removing WebSocket session {} after send failure: {}",
                            session.getId(), ex.getMessage());
                    closeQuietly(session);
                }
            }
        }
    }

    public int openSessionCount() {
        return sessions.size();
    }

    private void closeQuietly(WebSocketSession session) {
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.SERVER_ERROR);
            }
        } catch (IOException | RuntimeException ignored) {
            // Session is already unusable; it has been removed from the set.
        }
    }
}


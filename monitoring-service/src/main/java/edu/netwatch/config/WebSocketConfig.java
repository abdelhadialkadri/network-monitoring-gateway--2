package edu.netwatch.config;

import edu.netwatch.websocket.EventsWebSocketHandler;
import edu.netwatch.websocket.JwtHandshakeInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

/**
 * Registers the operator live-events endpoint at {@code /ws/events}.
 */
@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private final EventsWebSocketHandler eventsWebSocketHandler;
    private final JwtHandshakeInterceptor jwtHandshakeInterceptor;

    public WebSocketConfig(
            EventsWebSocketHandler eventsWebSocketHandler,
            JwtHandshakeInterceptor jwtHandshakeInterceptor
    ) {
        this.eventsWebSocketHandler = eventsWebSocketHandler;
        this.jwtHandshakeInterceptor = jwtHandshakeInterceptor;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(eventsWebSocketHandler, "/ws/events")
                .addInterceptors(jwtHandshakeInterceptor)
                // The live page is served by nginx from the same origin (https://localhost).
                .setAllowedOriginPatterns(
                        "https://localhost",
                        "https://localhost:*",
                        "https://127.0.0.1",
                        "https://127.0.0.1:*"
                );
    }
}


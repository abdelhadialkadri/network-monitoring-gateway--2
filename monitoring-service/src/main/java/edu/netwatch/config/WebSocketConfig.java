package edu.netwatch.config;

import edu.netwatch.websocket.EventsWebSocketHandler;
import edu.netwatch.websocket.JwtHandshakeInterceptor;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
public class WebSocketConfig implements WebSocketConfigurer {

    private static final String EVENTS_ENDPOINT = "/ws/events";
    private static final List<String> ALLOWED_LOCAL_ORIGINS = List.of(
            "https://localhost",
            "https://localhost:*",
            "https://127.0.0.1",
            "https://127.0.0.1:*"
    );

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
        registry.addHandler(eventsWebSocketHandler, EVENTS_ENDPOINT)
                .addInterceptors(jwtHandshakeInterceptor)
                .setAllowedOriginPatterns(ALLOWED_LOCAL_ORIGINS.toArray(String[]::new));
    }
}
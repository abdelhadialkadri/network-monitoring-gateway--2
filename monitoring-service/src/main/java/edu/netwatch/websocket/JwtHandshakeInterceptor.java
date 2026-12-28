package edu.netwatch.websocket;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.exception.ErrorResponse;
import edu.netwatch.exception.ErrorWriter;
import edu.netwatch.security.JwtService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Validates the operator JWT in the {@code token} query parameter during the WebSocket
 * handshake. Missing, malformed, expired or badly signed tokens are refused with 401 JSON.
 *
 * <p>Browsers cannot set an {@code Authorization} header on a WebSocket handshake, so the
 * token travels in the query string (see README for the tradeoff).
 */
@Component
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    public static final String TOKEN_PARAM = "token";
    public static final String VERIFIED_TOKEN_ATTRIBUTE = "netwatch.verifiedOperator";

    private static final Logger log = LoggerFactory.getLogger(JwtHandshakeInterceptor.class);

    private final JwtService jwtService;
    private final ErrorWriter errorWriter;
    private final ObjectMapper objectMapper;

    public JwtHandshakeInterceptor(
            JwtService jwtService,
            ErrorWriter errorWriter,
            ObjectMapper objectMapper
    ) {
        this.jwtService = jwtService;
        this.errorWriter = errorWriter;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean beforeHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Map<String, Object> attributes
    ) throws IOException {
        String token = UriComponentsBuilder.fromUri(request.getURI())
                .build()
                .getQueryParams()
                .getFirst(TOKEN_PARAM);
        Optional<JwtService.VerifiedToken> verified = jwtService.verify(token);
        if (verified.isEmpty()) {
            log.warn("Rejected WebSocket handshake on {}: missing or invalid token",
                    request.getURI().getPath());
            writeUnauthorized(request, response);
            return false;
        }
        attributes.put(VERIFIED_TOKEN_ATTRIBUTE, verified.get());
        return true;
    }

    @Override
    public void afterHandshake(
            ServerHttpRequest request,
            ServerHttpResponse response,
            WebSocketHandler wsHandler,
            Exception exception
    ) {
        // Nothing to clean up.
    }

    private void writeUnauthorized(ServerHttpRequest request, ServerHttpResponse response) {
        String message = "Missing or invalid token";
        String path = request.getURI().getPath();
        try {
            if (response instanceof ServletServerHttpResponse servletResponse) {
                jakarta.servlet.http.HttpServletResponse raw = servletResponse.getServletResponse();
                errorWriter.write(raw, HttpStatus.UNAUTHORIZED.value(), message, path);
                raw.flushBuffer();
                return;
            }
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            ErrorResponse body = new ErrorResponse(
                    HttpStatus.UNAUTHORIZED.value(),
                    HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                    message,
                    path,
                    Instant.now().toString()
            );
            response.getBody().write(objectMapper.writeValueAsString(body)
                    .getBytes(StandardCharsets.UTF_8));
            response.flush();
        } catch (IOException ex) {
            log.debug("Unable to write 401 handshake response: {}", ex.getMessage());
        }
    }
}


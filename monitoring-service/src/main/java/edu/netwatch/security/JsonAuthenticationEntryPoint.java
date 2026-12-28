package edu.netwatch.security;

import edu.netwatch.exception.ErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/**
 * Writes the common error JSON for missing or invalid credentials (401).
 */
@Component
public class JsonAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ErrorWriter errorWriter;

    public JsonAuthenticationEntryPoint(ErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException authException
    ) throws IOException {
        errorWriter.write(
                response,
                HttpServletResponse.SC_UNAUTHORIZED,
                "Missing or invalid authentication token",
                request.getRequestURI()
        );
    }
}


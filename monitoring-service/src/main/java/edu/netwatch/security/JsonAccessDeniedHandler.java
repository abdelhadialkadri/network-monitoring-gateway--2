package edu.netwatch.security;

import edu.netwatch.exception.ErrorWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Writes the common error JSON when an authenticated operator has the wrong role (403).
 */
@Component
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

    private final ErrorWriter errorWriter;

    public JsonAccessDeniedHandler(ErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        errorWriter.write(
                response,
                HttpServletResponse.SC_FORBIDDEN,
                "Access denied",
                request.getRequestURI()
        );
    }
}


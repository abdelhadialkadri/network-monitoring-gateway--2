package edu.netwatch.security;

import edu.netwatch.exception.ErrorWriter;
import edu.netwatch.model.Device;
import edu.netwatch.repository.DeviceRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;

/**
 * Authenticates device-facing requests with {@code X-Device-Key} before any controller runs.
 *
 * <p>Covers {@code /api/device/**} except {@code /api/device/register}. A missing, blank,
 * wrong or other device's key, and an unknown device ID, all produce the same 401 JSON so
 * the response does not reveal which device IDs exist.
 */
public class DeviceKeyFilter extends OncePerRequestFilter {

    private static final String DEVICE_PREFIX = "/api/device/";
    private static final String REGISTER_PATH = "/api/device/register";
    private static final String KEY_HEADER = "X-Device-Key";
    private static final String AUTH_FAILURE_MESSAGE = "Missing or invalid device key";

    private final DeviceRepository deviceRepository;
    private final ApiKeyHasher apiKeyHasher;
    private final ErrorWriter errorWriter;

    public DeviceKeyFilter(
            DeviceRepository deviceRepository,
            ApiKeyHasher apiKeyHasher,
            ErrorWriter errorWriter
    ) {
        this.deviceRepository = deviceRepository;
        this.apiKeyHasher = apiKeyHasher;
        this.errorWriter = errorWriter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && path.startsWith(contextPath)) {
            path = path.substring(contextPath.length());
        }
        if (REGISTER_PATH.equals(path)) {
            return true;
        }
        return !path.startsWith(DEVICE_PREFIX);
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String requestPath = request.getRequestURI();
        String contextPath = request.getContextPath();
        String path = contextPath != null && !contextPath.isEmpty() && requestPath.startsWith(contextPath)
                ? requestPath.substring(contextPath.length())
                : requestPath;

        String deviceId = extractDeviceId(path);
        String rawKey = request.getHeader(KEY_HEADER);

        if (deviceId == null || rawKey == null || rawKey.isBlank()) {
            reject(response, requestPath);
            return;
        }

        Optional<Device> device = deviceRepository.findById(deviceId);
        if (device.isEmpty()
                || !apiKeyHasher.matches(rawKey, device.get().getApiKeyHash())) {
            reject(response, requestPath);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String extractDeviceId(String path) {
        if (!path.startsWith(DEVICE_PREFIX)) {
            return null;
        }
        String rest = path.substring(DEVICE_PREFIX.length());
        int slash = rest.indexOf('/');
        String rawId = slash < 0 ? rest : rest.substring(0, slash);
        if (rawId.isEmpty()) {
            return null;
        }
        String decoded;
        try {
            decoded = UriUtils.decode(rawId, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (decoded.isBlank()
                || decoded.indexOf('/') >= 0
                || decoded.indexOf('\\') >= 0
                || decoded.indexOf('\0') >= 0
                || ".".equals(decoded)
                || "..".equals(decoded)) {
            return null;
        }
        return decoded;
    }

    private void reject(HttpServletResponse response, String path) throws IOException {
        errorWriter.write(response, HttpServletResponse.SC_UNAUTHORIZED, AUTH_FAILURE_MESSAGE, path);
    }
}


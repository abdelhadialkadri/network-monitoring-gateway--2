package edu.netwatch.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.netwatch.dto.RegisterDeviceRequest;
import edu.netwatch.dto.RegisterDeviceResponse;
import edu.netwatch.exception.ErrorWriter;
import edu.netwatch.model.Device;
import edu.netwatch.model.DeviceStatus;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.security.ApiKeyHasher;
import edu.netwatch.security.JsonAccessDeniedHandler;
import edu.netwatch.security.JsonAuthenticationEntryPoint;
import edu.netwatch.security.JwtService;
import edu.netwatch.security.SecurityConfig;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = DeviceApiController.class)
@Import({
        SecurityConfig.class,
        ApiKeyHasher.class,
        ErrorWriter.class,
        JwtService.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class
})
class DeviceKeyFilterWebMvcTest {

    private static final String DEVICE_ID = "NODE-001";
    private static final String CORRECT_KEY = "correct-device-api-key";
    private static final String OTHER_DEVICE_KEY = "another-devices-api-key";

    @Autowired private MockMvc mockMvc;
    @Autowired private ApiKeyHasher apiKeyHasher;

    @MockitoBean private DeviceRepository deviceRepository;
    @MockitoBean private DeviceService deviceService;
    @MockitoBean private MeasurementService measurementService;
    @MockitoBean private CommandService commandService;

    private Device deviceWithKey(String id, String rawKey) {
        Device device = new Device();
        device.setId(id);
        device.setName("Edge Node");
        device.setApiKeyHash(apiKeyHasher.hash(rawKey));
        device.setStatus(DeviceStatus.ONLINE);
        device.setRegisteredAt(Instant.parse("2026-12-22T10:00:00Z"));
        device.setLastSeen(Instant.parse("2026-12-22T10:00:00Z"));
        return device;
    }

    @BeforeEach
    void setUp() {
        when(deviceRepository.findById(DEVICE_ID))
                .thenReturn(Optional.of(deviceWithKey(DEVICE_ID, CORRECT_KEY)));
    }

    @Test
    void missingKeyReturns401JsonBeforeControllerRuns() throws Exception {
        mockMvc.perform(post("/api/device/" + DEVICE_ID + "/heartbeat"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing or invalid device key"))
                .andExpect(jsonPath("$.path").value("/api/device/" + DEVICE_ID + "/heartbeat"))
                .andExpect(jsonPath("$.timestamp").isString());
        verifyNoInteractions(deviceService);
    }

    @Test
    void blankKeyReturns401JsonBeforeControllerRuns() throws Exception {
        mockMvc.perform(post("/api/device/" + DEVICE_ID + "/heartbeat")
                        .header("X-Device-Key", "   "))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/device/" + DEVICE_ID + "/heartbeat"));
        verifyNoInteractions(deviceService);
    }

    @Test
    void wrongKeyReturns401JsonBeforeControllerRuns() throws Exception {
        mockMvc.perform(post("/api/device/" + DEVICE_ID + "/heartbeat")
                        .header("X-Device-Key", "wrong-key"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing or invalid device key"));
        verifyNoInteractions(deviceService);
    }

    @Test
    void anotherDevicesKeyReturns401JsonBeforeControllerRuns() throws Exception {
        mockMvc.perform(post("/api/device/" + DEVICE_ID + "/heartbeat")
                        .header("X-Device-Key", OTHER_DEVICE_KEY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Missing or invalid device key"));
        verifyNoInteractions(deviceService);
    }

    @Test
    void unknownDeviceReturns401JsonBeforeControllerRuns() throws Exception {
        when(deviceRepository.findById("NODE-404")).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/device/NODE-404/heartbeat")
                        .header("X-Device-Key", CORRECT_KEY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Missing or invalid device key"));
        verifyNoInteractions(deviceService);
    }

    @Test
    void validKeyAllowsHeartbeatAndControllerRuns() throws Exception {
        mockMvc.perform(post("/api/device/" + DEVICE_ID + "/heartbeat")
                        .header("X-Device-Key", CORRECT_KEY))
                .andExpect(status().isNoContent());
        verify(deviceService).heartbeat(DEVICE_ID);
    }

    @Test
    void validKeyAllowsGetCommandsNextWithoutOperatorJwt() throws Exception {
        when(commandService.claimNextCommand(DEVICE_ID)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/device/" + DEVICE_ID + "/commands/next")
                        .header("X-Device-Key", CORRECT_KEY))
                .andExpect(status().isNoContent());
        verify(commandService).claimNextCommand(DEVICE_ID);
    }

    @Test
    void registerIsExemptFromDeviceKey() throws Exception {
        when(deviceService.register(any(RegisterDeviceRequest.class)))
                .thenReturn(new RegisterDeviceResponse("NODE-009", "new-api-key"));

        mockMvc.perform(post("/api/device/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"NODE-009\",\"name\":\"Node 9\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "/api/devices/NODE-009"))
                .andExpect(jsonPath("$.deviceId").value("NODE-009"))
                .andExpect(jsonPath("$.apiKey").value("new-api-key"));
        verify(deviceService).register(any(RegisterDeviceRequest.class));
    }
}

package edu.netwatch.controller;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import edu.netwatch.config.WebMvcConfig;
import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.dto.CommandDtos;
import edu.netwatch.dto.DeviceDtos;
import edu.netwatch.dto.MeasurementDtos;
import edu.netwatch.exception.ErrorWriter;
import edu.netwatch.repository.DeviceRepository;
import edu.netwatch.security.ApiKeyHasher;
import edu.netwatch.security.JsonAccessDeniedHandler;
import edu.netwatch.security.JsonAuthenticationEntryPoint;
import edu.netwatch.security.JwtService;
import edu.netwatch.security.SecurityConfig;
import edu.netwatch.service.AlertService;
import edu.netwatch.service.CommandService;
import edu.netwatch.service.DeviceService;
import edu.netwatch.service.MeasurementService;
import edu.netwatch.service.StatsService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@WebMvcTest(controllers = {
        AuthController.class,
        DeviceController.class,
        AlertController.class,
        StatsController.class
})
@Import({
        SecurityConfig.class,
        ApiKeyHasher.class,
        ErrorWriter.class,
        JwtService.class,
        JsonAuthenticationEntryPoint.class,
        JsonAccessDeniedHandler.class,
        WebMvcConfig.class
})
class SecurityWebMvcTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private DeviceRepository deviceRepository;
    @MockitoBean private DeviceService deviceService;
    @MockitoBean private MeasurementService measurementService;
    @MockitoBean private CommandService commandService;
    @MockitoBean private AlertService alertService;
    @MockitoBean private StatsService statsService;

    private String loginAndGetToken(String username, String password, String expectedRole) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.token").isString())
                .andExpect(jsonPath("$.expiresIn").value(3600))
                .andExpect(jsonPath("$.role").value(expectedRole))
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.token");
    }

    @Test
    void loginSuccessReturnsJwtThatAuthorizesOperatorEndpointAndSetsResponseTimeHeader() throws Exception {
        String token = loginAndGetToken("operator", "operator123", "OPERATOR");
        when(statsService.getStats()).thenReturn(new MonitoringDtos.StatsResponse(
                Map.of("ONLINE", 2L), 5L, 1L, Map.of("PENDING", 1L)
        ));

        mockMvc.perform(get("/api/stats").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Response-Time"))
                .andExpect(jsonPath("$.measurements").value(5))
                .andExpect(jsonPath("$.openAlerts").value(1));
    }

    @Test
    void jwtOperatorAcknowledgeUsesUsernameFromSubject() throws Exception {
        String token = loginAndGetToken("operator", "operator123", "OPERATOR");
        MonitoringDtos.AlertResponse acknowledged = new MonitoringDtos.AlertResponse(
                7L, "NODE-001", "CPU_HIGH", 95.0, Instant.parse("2026-12-22T10:15:30Z"),
                true, "operator", Instant.parse("2026-12-22T10:16:00Z")
        );
        when(alertService.acknowledge(7L, "operator")).thenReturn(acknowledged);

        mockMvc.perform(post("/api/alerts/7/acknowledge")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acknowledged").value(true))
                .andExpect(jsonPath("$.acknowledgedBy").value("operator"));
        verify(alertService).acknowledge(7L, "operator");
    }

    @Test
    void adminLoginReturnsAdminRole() throws Exception {
        loginAndGetToken("admin", "admin123", "ADMIN");
    }

    @Test
    void loginWithWrongCredentialsReturns401CommonErrorJson() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"operator\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Invalid username or password"))
                .andExpect(jsonPath("$.path").value("/api/auth/login"))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void loginWithMissingFieldReturns400CommonErrorJson() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"operator\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message", containsString("password")))
                .andExpect(jsonPath("$.path").value("/api/auth/login"));
    }

    @Test
    void missingTokenReturns401CommonErrorJson() throws Exception {
        mockMvc.perform(get("/api/stats"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.message").value("Missing or invalid authentication token"))
                .andExpect(jsonPath("$.path").value("/api/stats"))
                .andExpect(jsonPath("$.timestamp").isString());
    }

    @Test
    void garbageBearerTokenReturns401CommonErrorJson() throws Exception {
        mockMvc.perform(get("/api/stats").header("Authorization", "Bearer not.a.jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/api/stats"));
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorCanReadDevicesAlertsAndStats() throws Exception {
        when(deviceService.listDevices(null)).thenReturn(List.of(
                new DeviceDtos.ListItem("NODE-001", "Node 1", "ONLINE",
                        Instant.parse("2026-12-22T10:00:00Z"), Instant.parse("2026-12-22T10:05:00Z"))
        ));
        when(alertService.listAlerts(true)).thenReturn(List.of(
                new MonitoringDtos.AlertResponse(1L, "NODE-001", "CPU_HIGH", 95.0,
                        Instant.parse("2026-12-22T10:15:30Z"), false, null, null)
        ));
        when(measurementService.getHistory("NODE-001", null, null, null)).thenReturn(List.of(
                new MeasurementDtos.HistoryItem(10L, Instant.parse("2026-12-22T10:15:30Z"),
                        95.0, 20.0, 100L, 200L)
        ));
        when(statsService.getStats()).thenReturn(new MonitoringDtos.StatsResponse(Map.of(), 0L, 0L, Map.of()));

        mockMvc.perform(get("/api/devices")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value("NODE-001"));
        mockMvc.perform(get("/api/devices/NODE-001/measurements")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10));
        mockMvc.perform(get("/api/alerts").param("open", "true")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(1));
        mockMvc.perform(get("/api/stats")).andExpect(status().isOk());
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorSendingCommandReturns403CommonErrorJsonAndControllerIsNotCalled() throws Exception {
        mockMvc.perform(post("/api/devices/NODE-001/commands")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"command\":\"GET_STATUS\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"))
                .andExpect(jsonPath("$.message").value("Access denied"))
                .andExpect(jsonPath("$.path").value("/api/devices/NODE-001/commands"))
                .andExpect(jsonPath("$.timestamp").isString());
        verify(commandService, never()).sendCommand(any(), any());
    }

    @Test
    @WithMockUser(username = "operator", roles = "OPERATOR")
    void operatorDeletingDeviceReturns403CommonErrorJson() throws Exception {
        mockMvc.perform(delete("/api/devices/NODE-001"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Access denied"));
        verify(deviceService, never()).deleteDevice(any());
    }

    @Test
    @WithMockUser(username = "admin", roles = "ADMIN")
    void adminCanSendCommandAndDeleteDevice() throws Exception {
        when(commandService.sendCommand(eq("NODE-001"), any(CommandDtos.CreateRequest.class)))
                .thenReturn(new CommandDtos.Response(41L, "GET_STATUS", "PENDING"));

        mockMvc.perform(post("/api/devices/NODE-001/commands")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"command\":\"GET_STATUS\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.commandId").value(41))
                .andExpect(jsonPath("$.status").value("PENDING"));
        mockMvc.perform(delete("/api/devices/NODE-001")).andExpect(status().isNoContent());
        verify(commandService).sendCommand(eq("NODE-001"), any(CommandDtos.CreateRequest.class));
        verify(deviceService).deleteDevice("NODE-001");
    }
}



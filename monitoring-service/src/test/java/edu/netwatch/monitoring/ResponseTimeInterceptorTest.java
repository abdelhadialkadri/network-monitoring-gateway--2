package edu.netwatch.monitoring;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.netwatch.controller.StatsController;
import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.service.StatsService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(OutputCaptureExtension.class)
class ResponseTimeInterceptorTest {

    private MockMvc mockMvc() {
        StatsService statsService = mock(StatsService.class);
        when(statsService.getStats()).thenReturn(new MonitoringDtos.StatsResponse(
                Map.of("ONLINE", 1L), 2L, 0L, Map.of()
        ));
        return MockMvcBuilders.standaloneSetup(new StatsController(statsService))
                .addInterceptors(new ResponseTimeInterceptor())
                .addFilters(new ResponseCachingFilter())
                .build();
    }

    @Test
    void addsResponseTimeHeaderAndLogsForwardedClientIp(CapturedOutput output) throws Exception {
        MvcResult result = mockMvc().perform(get("/api/stats")
                        .header("X-Forwarded-For", "203.0.113.7, 127.0.0.1")
                        .header("X-Real-IP", "127.0.0.1"))
                .andExpect(status().isOk())
                .andReturn();

        String header = result.getResponse().getHeader("X-Response-Time");
        assertNotNull(header);
        assertTrue(header.matches("\\d+ms"), "Unexpected X-Response-Time: " + header);
        assertTrue(output.getOut().contains("/api/stats"));
        assertTrue(output.getOut().contains("clientIp=203.0.113.7"));
        assertTrue(output.getOut().contains("forwardedFor=203.0.113.7, 127.0.0.1"));
    }

    @Test
    void fallsBackToRemoteAddressWhenNoForwardedHeaderIsPresent(CapturedOutput output) throws Exception {
        MvcResult result = mockMvc().perform(get("/api/stats"))
                .andExpect(status().isOk())
                .andReturn();

        assertNotNull(result.getResponse().getHeader("X-Response-Time"));
        assertTrue(output.getOut().contains("clientIp=127.0.0.1"));
    }
}



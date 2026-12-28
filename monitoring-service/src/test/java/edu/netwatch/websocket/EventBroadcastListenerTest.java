package edu.netwatch.websocket;

import static org.junit.jupiter.api.Assertions.assertEquals;
import edu.netwatch.service.event.MonitoringEvents;
import static org.mockito.Mockito.mock;
import edu.netwatch.service.event.MonitoringEvents;
import static org.mockito.Mockito.verify;
import edu.netwatch.service.event.MonitoringEvents;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.service.event.MonitoringEvents;
import org.junit.jupiter.api.Test;
import edu.netwatch.service.event.MonitoringEvents;
import org.mockito.ArgumentCaptor;
import edu.netwatch.service.event.MonitoringEvents;

class EventBroadcastListenerTest {

    private final EventsWebSocketHandler handler = mock(EventsWebSocketHandler.class);
    private final EventBroadcastListener listener =
            new EventBroadcastListener(handler, new ObjectMapper());

    private String broadcastPayload() {
        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(handler).broadcast(captor.capture());
        return captor.getValue();
    }

    @Test
    void alertRaisedSerializesExactContractJson() {
        listener.onAlertRaised(new MonitoringEvents.AlertRaisedEvent("NODE-007", "CPU_HIGH", 93.4));

        assertEquals(
                "{\"type\":\"ALERT_RAISED\",\"deviceId\":\"NODE-007\",\"rule\":\"CPU_HIGH\",\"value\":93.4}",
                broadcastPayload()
        );
    }

    @Test
    void offlineAlertKeepsValueKeyWithNull() {
        listener.onAlertRaised(new MonitoringEvents.AlertRaisedEvent("NODE-007", "DEVICE_OFFLINE", null));

        assertEquals(
                "{\"type\":\"ALERT_RAISED\",\"deviceId\":\"NODE-007\",\"rule\":\"DEVICE_OFFLINE\",\"value\":null}",
                broadcastPayload()
        );
    }

    @Test
    void deviceStatusSerializesExactContractJson() {
        listener.onDeviceStatusChanged(new MonitoringEvents.DeviceStatusEvent("NODE-012", "ONLINE", "OFFLINE"));

        assertEquals(
                "{\"type\":\"DEVICE_STATUS\",\"deviceId\":\"NODE-012\",\"from\":\"ONLINE\",\"to\":\"OFFLINE\"}",
                broadcastPayload()
        );
    }

    @Test
    void commandDoneSerializesExactContractJson() {
        listener.onCommandDone(new MonitoringEvents.CommandDoneEvent("NODE-003", 41L, "SUCCESS"));

        assertEquals(
                "{\"type\":\"COMMAND_DONE\",\"deviceId\":\"NODE-003\",\"commandId\":41,\"status\":\"SUCCESS\"}",
                broadcastPayload()
        );
    }
}


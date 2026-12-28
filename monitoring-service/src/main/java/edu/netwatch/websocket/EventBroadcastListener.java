package edu.netwatch.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import edu.netwatch.service.event.MonitoringEvents;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.service.event.MonitoringEvents;
import java.util.LinkedHashMap;
import edu.netwatch.service.event.MonitoringEvents;
import java.util.Map;
import edu.netwatch.service.event.MonitoringEvents;
import org.slf4j.Logger;
import edu.netwatch.service.event.MonitoringEvents;
import org.slf4j.LoggerFactory;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.stereotype.Component;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.transaction.event.TransactionPhase;
import edu.netwatch.service.event.MonitoringEvents;
import org.springframework.transaction.event.TransactionalEventListener;
import edu.netwatch.service.event.MonitoringEvents;

/**
 * Translates Student A's application events into the contract's WebSocket JSON messages
 * and broadcasts them after the database transaction commits.
 */
@Component
public class EventBroadcastListener {

    private static final Logger log = LoggerFactory.getLogger(EventBroadcastListener.class);

    private final EventsWebSocketHandler handler;
    private final ObjectMapper objectMapper;

    public EventBroadcastListener(EventsWebSocketHandler handler, ObjectMapper objectMapper) {
        this.handler = handler;
        this.objectMapper = objectMapper;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAlertRaised(MonitoringEvents.AlertRaisedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "ALERT_RAISED");
        payload.put("deviceId", event.deviceId());
        payload.put("rule", event.rule());
        payload.put("value", event.value());
        broadcast(payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDeviceStatusChanged(MonitoringEvents.DeviceStatusEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "DEVICE_STATUS");
        payload.put("deviceId", event.deviceId());
        payload.put("from", event.from());
        payload.put("to", event.to());
        broadcast(payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCommandDone(MonitoringEvents.CommandDoneEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "COMMAND_DONE");
        payload.put("deviceId", event.deviceId());
        payload.put("commandId", event.commandId());
        payload.put("status", event.status());
        broadcast(payload);
    }

    private void broadcast(Map<String, Object> payload) {
        try {
            String json = objectMapper.writeValueAsString(payload);
            handler.broadcast(json);
        } catch (JsonProcessingException ex) {
            log.error("Unable to serialize live event payload {}", payload, ex);
        } catch (RuntimeException ex) {
            log.error("Unable to broadcast live event payload {}", payload, ex);
        }
    }
}


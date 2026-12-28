package edu.netwatch.websocket;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.netwatch.service.event.AlertRaisedEvent;
import edu.netwatch.service.event.CommandDoneEvent;
import edu.netwatch.service.event.DeviceStatusEvent;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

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
    public void onAlertRaised(AlertRaisedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "ALERT_RAISED");
        payload.put("deviceId", event.deviceId());
        payload.put("rule", event.rule());
        payload.put("value", event.value());
        broadcast(payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onDeviceStatusChanged(DeviceStatusEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "DEVICE_STATUS");
        payload.put("deviceId", event.deviceId());
        payload.put("from", event.from());
        payload.put("to", event.to());
        broadcast(payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCommandDone(CommandDoneEvent event) {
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


package edu.netwatch.controller;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.service.AlertService;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService alertService;

    public AlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    @GetMapping
    public ResponseEntity<List<MonitoringDtos.AlertResponse>> listAlerts(
            @RequestParam(value = "open", defaultValue = "false") boolean open
    ) {
        return ResponseEntity.ok(alertService.listAlerts(open));
    }

    @PostMapping("/{id}/acknowledge")
    public ResponseEntity<MonitoringDtos.AlertResponse> acknowledge(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        String actor = (authentication != null && authentication.isAuthenticated()
                && authentication.getName() != null && !authentication.getName().isBlank())
                ? authentication.getName()
                : "anonymous";
        return ResponseEntity.ok(alertService.acknowledge(id, actor));
    }
}


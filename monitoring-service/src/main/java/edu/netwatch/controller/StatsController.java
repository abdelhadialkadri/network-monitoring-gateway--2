package edu.netwatch.controller;

import edu.netwatch.dto.MonitoringDtos;
import edu.netwatch.service.StatsService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    @GetMapping
    public ResponseEntity<MonitoringDtos.StatsResponse> getStats() {
        return ResponseEntity.ok(statsService.getStats());
    }
}


package com.scrooge.clientservice.controller;

import com.scrooge.clientservice.api.InboxMetricsResponse;
import com.scrooge.clientservice.service.InboxMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Exposes inbox operational metrics for monitoring integrations.
 */
@RestController
@RequestMapping("/api/v1/monitoring/inbox")
@RequiredArgsConstructor
public class InboxMetricsController {

    private final InboxMetricsService metricsService;

    @GetMapping
    public InboxMetricsResponse getMetrics() {
        return metricsService.snapshot();
    }
}

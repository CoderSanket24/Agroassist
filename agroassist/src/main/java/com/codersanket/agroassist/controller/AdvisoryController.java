package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import com.codersanket.agroassist.service.AdvisoryService;
import com.codersanket.agroassist.service.DashboardService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/advisories")
public class AdvisoryController {

    private final AdvisoryService advisoryService;
    private final DashboardService dashboardService;

    public AdvisoryController(AdvisoryService advisoryService, DashboardService dashboardService) {
        this.advisoryService = advisoryService;
        this.dashboardService = dashboardService;
    }

    @PostMapping
    public AdvisoryResponse ask(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AdvisoryRequest request) {
        AdvisoryResponse response = advisoryService.answerForAsk(request);
        dashboardService.recordAdvisory(jwt.getSubject(), request);
        return response;
    }
}

package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.service.DashboardService;
import com.codersanket.agroassist.service.DiseaseDetectionService;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/disease/detections")
public class DiseaseDetectionController {

    private final DiseaseDetectionService service;
    private final DashboardService dashboardService;

    public DiseaseDetectionController(DiseaseDetectionService service, DashboardService dashboardService) {
        this.service = service;
        this.dashboardService = dashboardService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DetectionRecord detectDisease(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam("image") MultipartFile image,
            @RequestParam("crop") @NotBlank @Size(max = 40) String crop,
            @RequestParam(value = "growthStage", required = false) @Size(max = 80) String growthStage,
            @RequestParam(value = "season", required = false) @Size(max = 40) String season,
            @RequestParam(value = "district", required = false) @Size(max = 100) String district,
            @RequestParam(value = "language", defaultValue = "en") @Pattern(regexp = "en|hi|mr") String language) {
        DetectionRecord detection = service.detect(crop, image, growthStage, season, district, language);
        dashboardService.recordDiseaseDetection(jwt.getSubject(), detection);
        return detection;
    }
}

package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.WeatherForecastResponse;
import com.codersanket.agroassist.service.DashboardService;
import com.codersanket.agroassist.service.WeatherService;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/weather")
public class WeatherController {

    private final WeatherService weatherService;
    private final DashboardService dashboardService;

    public WeatherController(WeatherService weatherService, DashboardService dashboardService) {
        this.weatherService = weatherService;
        this.dashboardService = dashboardService;
    }

    @GetMapping("/forecast")
    public WeatherForecastResponse getForecast(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam(required = false) @Size(max = 80) String crop,
            @RequestParam(required = false) @Size(max = 80) String growthStage) {
        WeatherForecastResponse forecast = weatherService.getForecast(latitude, longitude, crop, growthStage);
        dashboardService.recordWeatherCheck(jwt.getSubject(), forecast, crop);
        return forecast;
    }
}

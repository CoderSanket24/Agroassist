package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.WeatherForecastResponse;
import com.codersanket.agroassist.service.WeatherService;
import jakarta.validation.constraints.Size;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Validated
@RequestMapping("/api/v1/weather")
public class WeatherController {

    private final WeatherService weatherService;

    public WeatherController(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    @GetMapping("/forecast")
    public WeatherForecastResponse getForecast(
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam(required = false) @Size(max = 80) String crop,
            @RequestParam(required = false) @Size(max = 80) String growthStage) {
        return weatherService.getForecast(latitude, longitude, crop, growthStage);
    }
}

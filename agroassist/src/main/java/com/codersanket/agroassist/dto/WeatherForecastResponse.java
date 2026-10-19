package com.codersanket.agroassist.dto;

import java.util.List;

public record WeatherForecastResponse(
        Location location,
        CurrentConditions current,
        List<ForecastPeriod> forecast,
        List<String> farmingTips,
        String fetchedAtUtc,
        String source) {

    public record Location(String name, String country, double latitude, double longitude) {
    }

    public record CurrentConditions(
            String observedAtUtc,
            double temperatureC,
            double feelsLikeC,
            int humidityPercent,
            String condition,
            String description,
            int weatherCode,
            double windSpeedMetersPerSecond) {
    }

    public record ForecastPeriod(
            String timeUtc,
            double temperatureC,
            int humidityPercent,
            String condition,
            String description,
            int weatherCode,
            double windSpeedMetersPerSecond,
            double rainfallMm) {
    }
}

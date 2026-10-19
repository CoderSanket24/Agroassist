package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.WeatherForecastResponse;
import com.codersanket.agroassist.dto.WeatherForecastResponse.CurrentConditions;
import com.codersanket.agroassist.dto.WeatherForecastResponse.ForecastPeriod;
import com.codersanket.agroassist.dto.WeatherForecastResponse.Location;
import tools.jackson.databind.JsonNode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);
    private static final Duration TIP_WINDOW = Duration.ofHours(24);
    private static final String SOURCE = "OpenWeatherMap";

    private final RestClient weatherClient;
    private final String apiKey;

    public WeatherService(
            RestClient.Builder restClientBuilder,
            @Value("${services.weather.base-url}") String baseUrl,
            @Value("${services.weather.api-key:}") String apiKey) {
        this.weatherClient = restClientBuilder.baseUrl(baseUrl).build();
        this.apiKey = apiKey;
    }

    public WeatherForecastResponse getForecast(
            double latitude,
            double longitude,
            String crop,
            String growthStage) {
        if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0
                || !Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Latitude must be between -90 and 90, and longitude between -180 and 180");
        }
        if (!StringUtils.hasText(apiKey)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Weather forecasts are not configured. Set OPENWEATHER_API_KEY in the Spring environment.");
        }

        JsonNode currentPayload = request("/weather", latitude, longitude);
        JsonNode forecastPayload = request("/forecast", latitude, longitude);
        CurrentConditions current = mapCurrent(currentPayload);
        List<ForecastPeriod> forecast = mapForecast(forecastPayload);
        Location location = new Location(
                requiredText(currentPayload, "name"),
                optionalText(currentPayload.path("sys"), "country"),
                latitude,
                longitude);

        return new WeatherForecastResponse(
                location,
                current,
                forecast,
                farmingTips(current, forecast, crop, growthStage),
                Instant.now().toString(),
                SOURCE);
    }

    private JsonNode request(String endpoint, double latitude, double longitude) {
        try {
            JsonNode response = weatherClient.get()
                    .uri(uriBuilder -> uriBuilder.path(endpoint)
                            .queryParam("lat", latitude)
                            .queryParam("lon", longitude)
                            .queryParam("units", "metric")
                            .queryParam("lang", "en")
                            .queryParam("appid", apiKey)
                            .build())
                    .retrieve()
                    .body(JsonNode.class);
            if (response == null || response.isNull()) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                        "The weather provider returned an empty response");
            }
            return response;
        } catch (RestClientResponseException exception) {
            log.warn("OpenWeatherMap {} endpoint returned HTTP {}", endpoint,
                    exception.getStatusCode().value());
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The weather provider could not return a forecast right now");
        } catch (RestClientException exception) {
            log.warn("OpenWeatherMap {} endpoint request failed", endpoint);
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The weather provider is temporarily unavailable");
        }
    }

    private CurrentConditions mapCurrent(JsonNode payload) {
        JsonNode main = payload.path("main");
        JsonNode condition = firstWeatherCondition(payload);
        return new CurrentConditions(
                Instant.ofEpochSecond(requiredLong(payload, "dt")).toString(),
                requiredDouble(main, "temp"),
                requiredDouble(main, "feels_like"),
                requiredInt(main, "humidity"),
                requiredText(condition, "main"),
                requiredText(condition, "description"),
                requiredInt(condition, "id"),
                requiredDouble(payload.path("wind"), "speed"));
    }

    private List<ForecastPeriod> mapForecast(JsonNode payload) {
        JsonNode entries = payload.path("list");
        if (!entries.isArray() || entries.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned no forecast periods");
        }

        List<ForecastPeriod> periods = new ArrayList<>(entries.size());
        for (JsonNode entry : entries) {
            JsonNode main = entry.path("main");
            JsonNode condition = firstWeatherCondition(entry);
            periods.add(new ForecastPeriod(
                    Instant.ofEpochSecond(requiredLong(entry, "dt")).toString(),
                    requiredDouble(main, "temp"),
                    requiredInt(main, "humidity"),
                    requiredText(condition, "main"),
                    requiredText(condition, "description"),
                    requiredInt(condition, "id"),
                    requiredDouble(entry.path("wind"), "speed"),
                    optionalDouble(entry.path("rain"), "3h")));
        }
        return List.copyOf(periods);
    }

    private List<String> farmingTips(
            CurrentConditions current,
            List<ForecastPeriod> forecast,
            String requestedCrop,
            String requestedGrowthStage) {
        Instant now = Instant.now();
        Instant cutoff = now.plus(TIP_WINDOW);
        List<ForecastPeriod> nextDay = forecast.stream()
                .filter(period -> {
                    Instant forecastTime = Instant.parse(period.timeUtc());
                    return !forecastTime.isBefore(now) && !forecastTime.isAfter(cutoff);
                })
                .toList();
        List<String> tips = new ArrayList<>();

        double rainfall = nextDay.stream().mapToDouble(ForecastPeriod::rainfallMm).sum();
        double maxTemperature = Math.max(current.temperatureC(),
                nextDay.stream().mapToDouble(ForecastPeriod::temperatureC).max().orElse(current.temperatureC()));
        double minTemperature = Math.min(current.temperatureC(),
                nextDay.stream().mapToDouble(ForecastPeriod::temperatureC).min().orElse(current.temperatureC()));
        double maxWind = Math.max(current.windSpeedMetersPerSecond(),
                nextDay.stream().mapToDouble(ForecastPeriod::windSpeedMetersPerSecond)
                        .max().orElse(current.windSpeedMetersPerSecond()));
        boolean thunderstorm = nextDay.stream().anyMatch(period -> period.weatherCode() >= 200
                && period.weatherCode() < 300);

        if (thunderstorm) {
            tips.add("Thunderstorms are forecast. Stay out of open fields during lightning and secure loose equipment.");
        }
        if (rainfall >= 20.0) {
            tips.add("Heavy rain may occur in the next 24 hours. Check field drainage and avoid watering meanwhile.");
        } else if (rainfall >= 2.0) {
            String crop = StringUtils.hasText(requestedCrop) ? " for " + requestedCrop.trim() : "";
            tips.add("Rain is forecast in the next 24 hours" + crop
                    + ". Check soil moisture before irrigating and avoid spraying while rain is imminent.");
        }
        if (maxTemperature >= 35.0) {
            tips.add("High temperatures are forecast. Check soil moisture, protect young plants from heat stress, "
                    + "and plan field work for cooler hours.");
        }
        if (minTemperature <= 5.0) {
            tips.add("Low temperatures are forecast. Check local crop guidance and protect sensitive seedlings.");
        }
        if (maxWind >= 10.0) {
            tips.add("Strong winds are forecast. Delay spraying and secure plant supports and lightweight equipment.");
        }
        if (tips.isEmpty()) {
            String cropStage = StringUtils.hasText(requestedCrop)
                    ? " for " + requestedCrop.trim()
                            + (StringUtils.hasText(requestedGrowthStage)
                                    ? " at " + requestedGrowthStage.trim()
                                    : "")
                    : "";
            tips.add("No major weather-related action is indicated" + cropStage
                    + " by this forecast. Continue checking local field conditions.");
        }
        return List.copyOf(tips);
    }

    private JsonNode firstWeatherCondition(JsonNode payload) {
        JsonNode conditions = payload.path("weather");
        if (!conditions.isArray() || conditions.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned no condition details");
        }
        return conditions.get(0);
    }

    private String requiredText(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.isTextual() || !StringUtils.hasText(value.asText())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned incomplete data");
        }
        return value.asText();
    }

    private String optionalText(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        return value.isTextual() ? value.asText() : "";
    }

    private long requiredLong(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.canConvertToLong()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned incomplete data");
        }
        return value.asLong();
    }

    private int requiredInt(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.canConvertToInt()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned incomplete data");
        }
        return value.asInt();
    }

    private double requiredDouble(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.isNumber() || !Double.isFinite(value.asDouble())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The weather provider returned incomplete data");
        }
        return value.asDouble();
    }

    private double optionalDouble(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        return value.isNumber() && Double.isFinite(value.asDouble()) ? value.asDouble() : 0.0;
    }
}

package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.DashboardResponse;
import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.dto.WeatherForecastResponse;
import com.codersanket.agroassist.entity.ActivityType;
import com.codersanket.agroassist.entity.FarmerActivity;
import com.codersanket.agroassist.entity.User;
import com.codersanket.agroassist.repository.FarmerActivityRepository;
import com.codersanket.agroassist.repository.UserRepository;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DashboardService {

    private static final int RECENT_ACTIVITY_LIMIT = 10;
    private static final String GENERAL_QUESTION = "General farming question";

    private final FarmerActivityRepository activityRepository;
    private final UserRepository userRepository;

    public DashboardService(FarmerActivityRepository activityRepository, UserRepository userRepository) {
        this.activityRepository = activityRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public void recordAdvisory(String farmerSubject, AdvisoryRequest request) {
        String crop = request.context() == null ? null : request.context().crop();
        String summary = StringUtils.hasText(crop)
                ? "Farming question about " + crop.trim()
                : GENERAL_QUESTION;
        record(farmerSubject, ActivityType.ADVISORY, "Advisory", summary);
    }

    @Transactional
    public void recordWeatherCheck(String farmerSubject, WeatherForecastResponse forecast, String crop) {
        String location = forecast.location().name();
        String summary = "Forecast for " + location + ": " + forecast.current().condition()
                + ", " + Math.round(forecast.current().temperatureC()) + "°C";
        if (StringUtils.hasText(crop)) {
            summary += " · " + crop.trim();
        }
        record(farmerSubject, ActivityType.WEATHER, "Weather check", summary);
    }

    @Transactional
    public void recordDiseaseDetection(String farmerSubject, DetectionRecord detection) {
        String outcome = detection.disease() == null
                ? detection.status().replace('_', ' ')
                : detection.disease().name();
        String summary = titleCase(detection.crop()) + " · " + outcome;
        record(farmerSubject, ActivityType.DISEASE_DETECTION, "Leaf image scan", summary);
    }

    @Transactional(readOnly = true)
    public DashboardResponse getDashboard(String farmerSubject) {
        User farmer = findFarmer(farmerSubject);
        UUID farmerId = farmer.getPublicId();
        long advisoryCount = count(farmerId, ActivityType.ADVISORY);
        long weatherCheckCount = count(farmerId, ActivityType.WEATHER);
        long diseaseDetectionCount = count(farmerId, ActivityType.DISEASE_DETECTION);
        DashboardResponse.ActivitySummary summary = new DashboardResponse.ActivitySummary(
                advisoryCount,
                weatherCheckCount,
                diseaseDetectionCount,
                advisoryCount + weatherCheckCount + diseaseDetectionCount);
        List<DashboardResponse.RecentActivity> recent = activityRepository
                .findRecentForFarmer(farmerId, PageRequest.of(0, RECENT_ACTIVITY_LIMIT))
                .stream()
                .map(activity -> new DashboardResponse.RecentActivity(
                        activity.getPublicId(),
                        apiType(activity.getType()),
                        activity.getTitle(),
                        activity.getSummary(),
                        activity.getCreatedAt()))
                .toList();

        return new DashboardResponse(
                farmer.getPublicId(),
                farmer.getName(),
                farmer.getDistrict(),
                farmer.getPreferredLanguage(),
                summary,
                recent);
    }

    private void record(String farmerSubject, ActivityType type, String title, String summary) {
        User farmer = findFarmer(farmerSubject);
        activityRepository.save(new FarmerActivity(farmer, type, title, summary));
    }

    private User findFarmer(String subject) {
        UUID farmerId;
        try {
            farmerId = UUID.fromString(subject);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid access token");
        }
        return userRepository.findByPublicId(farmerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Farmer profile not found"));
    }

    private long count(UUID farmerId, ActivityType type) {
        return activityRepository.countForFarmerAndType(farmerId, type);
    }

    private String apiType(ActivityType type) {
        return switch (type) {
            case ADVISORY -> "advisory";
            case WEATHER -> "weather";
            case DISEASE_DETECTION -> "diseaseDetection";
        };
    }

    private String titleCase(String value) {
        if (!StringUtils.hasText(value)) {
            return "Crop";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return Character.toUpperCase(normalized.charAt(0)) + normalized.substring(1);
    }
}

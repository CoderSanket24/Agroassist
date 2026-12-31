package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.dto.DiseasePrediction;
import com.codersanket.agroassist.dto.VisionInferenceResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class DiseaseDetectionService {

    private static final Logger log = LoggerFactory.getLogger(DiseaseDetectionService.class);
    private static final long DEFAULT_MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    private static final Set<String> SUPPORTED_CROPS = Set.of(
            "apple", "banana", "blueberry", "cauliflower", "cherry", "chilli", "corn", "grape",
            "groundnut", "orange", "peach", "pepper", "potato", "radish", "raspberry", "soybean",
            "squash", "strawberry", "tomato");

    private final RestClient visionClient;
    private final AdvisoryService advisoryService;
    private final double minimumAdviceConfidence;
    private final long maxImageBytes;
    private final String predictEndpoint;

    public DiseaseDetectionService(
            RestClient.Builder restClientBuilder,
            AdvisoryService advisoryService,
            @Value("${services.yolo.base-url}") String yoloBaseUrl,
            @Value("${services.yolo.predict-endpoint}") String predictEndpoint,
            @Value("${services.disease.minimum-advice-confidence:0.55}") double minimumAdviceConfidence,
            @Value("${services.disease.max-image-bytes:10485760}") long maxImageBytes) {
        this.visionClient = restClientBuilder.baseUrl(yoloBaseUrl).build();
        this.advisoryService = advisoryService;
        if (minimumAdviceConfidence < 0.0 || minimumAdviceConfidence > 1.0) {
            throw new IllegalArgumentException("Disease advice confidence must be between 0 and 1");
        }
        this.minimumAdviceConfidence = minimumAdviceConfidence;
        this.maxImageBytes = maxImageBytes > 0 ? maxImageBytes : DEFAULT_MAX_IMAGE_BYTES;
        this.predictEndpoint = predictEndpoint;
    }

    public DetectionRecord detect(
            String requestedCrop,
            MultipartFile image,
            String growthStage,
            String season,
            String district,
            String language) {
        String crop = normalizeCrop(requestedCrop);
        if (!SUPPORTED_CROPS.contains(crop)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unsupported crop. Supported crops: "
                            + String.join(", ", SUPPORTED_CROPS.stream().sorted().toList()));
        }
        validateImage(image);

        VisionInferenceResponse inference = runInference(crop, image);
        if (inference == null || inference.status() == null || !crop.equals(inference.crop()) || !Set.of(
                "detected", "healthy", "not_detected").contains(inference.status())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The vision service returned an invalid disease result");
        }
        if (!"not_detected".equals(inference.status()) && inference.prediction() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The vision service omitted its disease prediction");
        }
        if (inference.prediction() != null
                && ("healthy".equals(inference.status()) != inference.prediction().healthy())) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The vision service returned inconsistent prediction fields");
        }

        if (!"detected".equals(inference.status())) {
            String adviceStatus = "not_applicable";
            String adviceMessage = "healthy".equals(inference.status())
                    ? "No treatment advice is needed for a healthy prediction. If symptoms continue, retake the photo or contact a local agriculture officer."
                    : "No management advice was generated because the image did not produce a confident disease detection.";
            return new DetectionRecord(UUID.randomUUID(), inference.status(), crop, inference.prediction(),
                    inference.message(), adviceStatus, adviceMessage, null);
        }

        DiseasePrediction prediction = inference.prediction();
        if (prediction.confidence() < minimumAdviceConfidence) {
            return new DetectionRecord(UUID.randomUUID(), inference.status(), crop, prediction,
                    inference.message(), "low_confidence",
                    "The image result is uncertain, so management advice was withheld. Retake a clear close-up photo before acting.",
                    null);
        }

        AdvisoryResponse advice = null;
        String adviceStatus;
        String adviceMessage;
        try {
            String question = "An image screening model predicts " + prediction.name() + " in " + crop
                    + ". Give concise, source-supported steps for what the farmer should inspect, "
                    + "what to do now, and how to reduce recurrence. Do not invent pesticide names or doses. "
                    + "If the sources do not support a safe recommendation, say so.";
            advice = advisoryService.answer(new AdvisoryRequest(
                    question,
                    language,
                    new AdvisoryContext(crop, growthStage, season, district)));
            adviceStatus = advice.sourceOnly() ? "source_only" : advice.needsMoreContext() ? "insufficient_evidence" : "available";
            adviceMessage = advice.sourceOnly() ? null : advice.needsMoreContext()
                    ? "The image result is available, but the knowledge sources did not support specific management advice."
                    : "Review the cited passages and confirm the symptoms in the field before taking action.";
        } catch (RuntimeException exception) {
            log.warn("Management advice generation failed for {} in {}", prediction.name(), crop, exception);
            adviceStatus = "unavailable";
            adviceMessage = "Disease detection succeeded, but source-based advice is temporarily unavailable. Try again later.";
        }

        return new DetectionRecord(UUID.randomUUID(), inference.status(), crop, prediction,
                inference.message(), adviceStatus, adviceMessage, advice);
    }

    private VisionInferenceResponse runInference(String crop, MultipartFile image) {
        Resource fileResource;
        try {
            byte[] bytes = image.getBytes();
            String filename = safeFilename(image.getOriginalFilename());
            fileResource = new ByteArrayResource(bytes) {
                @Override
                public String getFilename() {
                    return filename;
                }
            };
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The image could not be read", exception);
        }

        HttpHeaders imageHeaders = new HttpHeaders();
        String contentType = image.getContentType();
        imageHeaders.setContentType(imageMediaType(contentType));

        MultiValueMap<String, Object> multipartData = new LinkedMultiValueMap<>();
        multipartData.add("file", new HttpEntity<>(fileResource, imageHeaders));
        multipartData.add("crop", crop);

        try {
            return visionClient.post()
                    .uri(predictEndpoint)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(multipartData)
                    .retrieve()
                    .body(VisionInferenceResponse.class);
        } catch (ResourceAccessException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The local disease-detection service is unavailable", exception);
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().is4xxClientError()) {
                throw new ResponseStatusException(exception.getStatusCode(),
                        "The uploaded image was rejected by the local disease-detection service", exception);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The local disease-detection service rejected the request", exception);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "The local disease-detection service returned an invalid response", exception);
        }
    }

    private void validateImage(MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Upload a non-empty leaf image");
        }
        if (image.getSize() > maxImageBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "Image must be 10 MB or smaller");
        }
        String contentType = image.getContentType();
        if (StringUtils.hasText(contentType) && !contentType.toLowerCase(Locale.ROOT).startsWith("image/")) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "Upload an image file such as JPEG, PNG, or WebP");
        }
    }

    private MediaType imageMediaType(String contentType) {
        if (!StringUtils.hasText(contentType)) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
        try {
            return MediaType.parseMediaType(contentType);
        } catch (IllegalArgumentException exception) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    private String normalizeCrop(String crop) {
        String normalized = crop == null ? "" : crop.trim().toLowerCase(Locale.ROOT).replace('_', ' ')
                .replaceAll("\\s+", " ");
        return switch (normalized) {
            case "maize" -> "corn";
            case "bell pepper" -> "pepper";
            case "chili" -> "chilli";
            default -> normalized;
        };
    }

    private String safeFilename(String filename) {
        if (!StringUtils.hasText(filename)) {
            return "leaf-image";
        }
        String basename = filename.replace('\\', '/');
        basename = basename.substring(basename.lastIndexOf('/') + 1).replaceAll("[\\r\\n\"]", "_");
        return basename.isBlank() ? "leaf-image" : basename;
    }
}

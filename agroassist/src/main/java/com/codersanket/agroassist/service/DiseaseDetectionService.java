package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.DetectionRecord;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class DiseaseDetectionService {

    @Value("${services.yolo.base-url}")
    private String yoloBaseUrl;

    @Value("${services.yolo.predict-endpoint}")
    private String predictEndpoint;

    public String detectionRecord(){
        RestClient restClient = RestClient.builder()
                .baseUrl(yoloBaseUrl)
                .build();

        DetectionRecord response = restClient.post()
                .uri(predictEndpoint)
                .retrieve()
                .body(DetectionRecord.class);

        if (response==null) return "Internal Server Error";

        return response.getMessage();
    }
}

package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.DetectionRecord;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@Service
@RequiredArgsConstructor
public class DiseaseDetectionService {

    @Value("${services.yolo.base-url}")
    private String yoloBaseUrl;

    @Value("${services.yolo.predict-endpoint}")
    private String predictEndpoint;

    public DetectionRecord detectionRecord(String crop, MultipartFile image) throws IOException {


        Resource fileResource = new ByteArrayResource(image.getBytes()){
            @Override
            public String getFilename() {
                return image.getOriginalFilename();
            }
        };

        MultiValueMap<String, Object> multipartData = new LinkedMultiValueMap<>();
        multipartData.add("file", fileResource);
        multipartData.add("crop", crop);

        RestClient restClient = RestClient.builder()
                .baseUrl(yoloBaseUrl)
                .build();

        DetectionRecord response = restClient.post()
                .uri(predictEndpoint)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(multipartData)
                .retrieve()
                .body(DetectionRecord.class);

        return response;
    }
}

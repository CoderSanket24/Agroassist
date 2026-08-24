package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.service.DiseaseDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/disease")
@RequiredArgsConstructor
public class DiseaseDetectionController {

    private final DiseaseDetectionService service;

    @PostMapping(value = "detect", consumes = {MediaType.MULTIPART_FORM_DATA_VALUE})
    public ResponseEntity<DetectionRecord> detectDisease(
            @RequestParam String crop,
            @RequestParam MultipartFile image
            ) throws IOException {
        DetectionRecord response = service.detectionRecord(crop, image);
        return ResponseEntity.ok(response);
    }
}

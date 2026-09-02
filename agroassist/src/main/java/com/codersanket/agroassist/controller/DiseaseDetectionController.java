package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.DetectionRecord;
import com.codersanket.agroassist.service.DiseaseDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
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
            @RequestParam MultipartFile file
            ) throws IOException {
        DetectionRecord response = service.detectionRecord(crop, file);
        return ResponseEntity.ok(response);
    }
}

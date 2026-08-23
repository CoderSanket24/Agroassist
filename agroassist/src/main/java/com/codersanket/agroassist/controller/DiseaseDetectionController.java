package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.service.DiseaseDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/disease")
@RequiredArgsConstructor
public class DiseaseDetectionController {

    private final DiseaseDetectionService service;

    @PostMapping("detect")
    public ResponseEntity<String> detectDisease(){
        String response = service.detectionRecord();
        return ResponseEntity.ok(response);
    }
}

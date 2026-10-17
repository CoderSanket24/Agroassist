package com.codersanket.agroassist.dto;

public record VisionInferenceResponse(
        String status,
        String crop,
        DiseasePrediction prediction,
        String message) {
}

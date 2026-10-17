package com.codersanket.agroassist.dto;

import java.util.UUID;

public record DetectionRecord(
        UUID detectionId,
        String status,
        String crop,
        DiseasePrediction disease,
        String message,
        String adviceStatus,
        String adviceMessage,
        AdvisoryResponse advice) {
}

package com.codersanket.agroassist.dto;

public record DiseasePrediction(
        String classLabel,
        String name,
        double confidence,
        boolean healthy) {
}

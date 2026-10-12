package com.codersanket.agroassist.dto;

import java.util.UUID;

public record FarmerProfileResponse(
        UUID farmerId,
        String name,
        String phone,
        String district,
        String preferredLanguage) {
}

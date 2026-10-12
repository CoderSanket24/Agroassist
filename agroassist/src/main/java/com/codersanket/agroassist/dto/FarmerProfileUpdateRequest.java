package com.codersanket.agroassist.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record FarmerProfileUpdateRequest(
        @Size(min = 1, max = 100) String name,
        @Size(max = 100) String district,
        @Pattern(regexp = "^(en|hi|mr)$") String preferredLanguage) {
}

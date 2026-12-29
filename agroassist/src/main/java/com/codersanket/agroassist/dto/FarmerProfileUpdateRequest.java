package com.codersanket.agroassist.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record FarmerProfileUpdateRequest(
        @Size(max = 100) @Pattern(regexp = "(?s).*\\S.*", message = "Name cannot be blank") String name,
        @Size(max = 100) String district,
        @Pattern(regexp = "^(en|hi|mr)$") String preferredLanguage) {
}

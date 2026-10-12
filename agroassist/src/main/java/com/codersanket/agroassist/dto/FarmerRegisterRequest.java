package com.codersanket.agroassist.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record FarmerRegisterRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Pattern(regexp = "^\\+?[1-9]\\d{9,14}$") String phone,
        @NotBlank @Size(min = 10, max = 72) String password,
        @Size(max = 100) String district,
        @Pattern(regexp = "^(en|hi|mr)$") String preferredLanguage) {
}

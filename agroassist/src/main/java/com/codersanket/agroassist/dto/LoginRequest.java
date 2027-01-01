package com.codersanket.agroassist.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Pattern(regexp = "^\\+?[1-9]\\d{9,14}$") String phone,
        @NotBlank @Size(min = 10, max = 72) String password,
        @Pattern(regexp = "^(en|hi|mr)$") String preferredLanguage) {
}

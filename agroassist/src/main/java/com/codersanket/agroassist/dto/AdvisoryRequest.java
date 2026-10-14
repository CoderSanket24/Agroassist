package com.codersanket.agroassist.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record AdvisoryRequest(
        @NotBlank @Size(max = 2000) String question,
        @Pattern(regexp = "^(en|hi|mr)$") String language,
        @Valid AdvisoryContext context) {
}

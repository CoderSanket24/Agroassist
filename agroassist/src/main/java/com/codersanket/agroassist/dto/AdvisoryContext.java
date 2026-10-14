package com.codersanket.agroassist.dto;

import jakarta.validation.constraints.Size;

public record AdvisoryContext(
        @Size(max = 80) String crop,
        @Size(max = 80) String growthStage,
        @Size(max = 40) String season,
        @Size(max = 100) String district) {
}

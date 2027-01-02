package com.codersanket.agroassist.dto;

import java.util.List;
import java.util.UUID;

public record AdvisoryResponse(
        UUID advisoryId,
        String answer,
        String language,
        AdvisoryConfidence confidence,
        String whyThisAdvice,
        List<AdvisoryCitation> citations,
        boolean needsMoreContext,
        boolean sourceOnly,
        boolean generalAi) {
}

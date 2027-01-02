package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.*;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;

/** Optional live check. Only synthetic wheat questions are sent. No farmer data or private PDFs. */
@EnabledIfEnvironmentVariable(named = "AGROASSIST_CHECK_GENERAL", matches = "true")
class GeneralAdviceIT {
    @Test
    void wheatWithoutSources() {
        var transport = AdvisoryModelConfig.model(AdvisoryModelConfig.Provider.GROQ,
                System.getenv().getOrDefault("GROQ_MODEL", "openai/gpt-oss-120b"), System.getenv("GROQ_API_KEY"),
                "https://api.groq.com/openai/v1", Duration.ofSeconds(15), Duration.ofSeconds(90));
        var service = new AdvisoryService(q -> List.of(), new AdvisoryAnswerClient(new ObjectMapper(), transport, null), 0.45);
        for (var question : List.of(
                new AdvisoryRequest("गेहूँ की खेती कब शुरू कर सकते हैं?", "hi", null),
                new AdvisoryRequest("गव्हाची पेरणी कधी करावी?", "mr", null),
                new AdvisoryRequest("When can I start farming wheat?", "en", null))) {
            var result = service.answerForAsk(question);
            System.out.printf("WHEAT %s general=%s%n", question.language(), result.generalAi());
            assertTrue(result.generalAi(), question.language());
            assertTrue(result.citations().isEmpty());
            assertNull(result.confidence());
        }
    }
}

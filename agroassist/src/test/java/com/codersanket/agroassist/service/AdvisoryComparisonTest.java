package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import tools.jackson.databind.ObjectMapper;

class AdvisoryComparisonTest {
    @Test
    void baselineGetsOnlyTheQuestionAndFarmContext() {
        var json = new ObjectMapper();
        var item = json.readTree("""
                {"question":"Which soil?", "context":{"crop":"rice","district":"Pune"},
                 "reference":"secret reference", "source":"secret document", "answerable":true}
                """);
        var prompt = AdvisoryComparisonIT.baselinePrompt(AdvisoryComparisonIT.request(item));
        assertTrue(prompt.contains("Which soil?"));
        assertTrue(prompt.contains("rice"));
        assertTrue(prompt.contains("Pune"));
        assertFalse(prompt.contains("secret"));
        assertFalse(prompt.contains("answerable"));
    }

    @Test
    void localSearchUsesCropSeasonAndDistrictButIgnoresTheAnswerKey() throws Exception {
        EmbeddingModel model = mock(EmbeddingModel.class);
        when(model.embed(anyString())).thenReturn(new float[] {1, 0});
        var search = new PublicSummarySearch(model, 16);
        var cases = new ObjectMapper().readTree(Path.of("../evaluation/cases.json").toFile());
        for (var item : cases) {
            var results = search.search(AdvisoryComparisonIT.request(item));
            if (item.path("source").isNull()) {
                assertTrue(results.isEmpty());
            } else {
                assertTrue(results.stream().anyMatch(c -> c.citation().sourceId().equals(item.path("source").asString())
                        && c.citation().page() == item.path("page").asInt()), item.path("id").asString());
                assertTrue(results.stream().allMatch(c -> c.citation().summary()));
            }
        }
        var plain = search.search(new AdvisoryRequest("When should I sow?", "en",
                new AdvisoryContext("paddy", null, "rainy", "Raigad")));
        assertTrue(plain.stream().allMatch(c -> c.citation().sourceId().startsWith("icar-")));
        assertTrue(plain.stream().noneMatch(c -> c.citation().page() == 168));
    }

    @Test
    void cosineScoreUsesNormalizedScaleAndRejectsInvalidVectors() {
        float[] a = {2, 0};
        assertEquals(1, PublicSummarySearch.score(a, new float[] {1, 0}));
        assertEquals(0, PublicSummarySearch.score(a, new float[] {-1, 0}));
        assertEquals(0.5, PublicSummarySearch.score(a, new float[] {0, 3}));
        assertThrows(IllegalArgumentException.class, () -> PublicSummarySearch.score(a, new float[2]));
        assertThrows(IllegalArgumentException.class, () -> PublicSummarySearch.score(a, new float[3]));
    }
}

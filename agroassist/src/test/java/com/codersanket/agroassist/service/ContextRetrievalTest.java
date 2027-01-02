package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;

class ContextRetrievalTest {
    @Test
    void usesOneNamedCropForTimingAndExcludesDiseasePagesWithoutChangingTheFarmersInput() {
        var disease = new RetrievedChunk("d", "Rust", null, 0.8, List.of("plant-pathology"));
        var query = new AdvisoryRequest("गेहूँ की खेती कब शुरू कर सकते हैं?", "hi", null);
        var service = new AdvisoryService(q -> {
            assertEquals("wheat", q.context().crop());
            return List.of(disease);
        }, null, 0.45);
        assertTrue(service.retrieve(query).isEmpty());
        assertNull(query.context());
        for (String text : List.of("When should I plant wheat and rice?", "When does wheat rust appear?")) {
            MultilingualQueries.retrieve(new AdvisoryRequest(text, "en", null), q -> {
                assertNull(q.context());
                return List.of();
            }, 0.45);
        }
    }

    @Test
    void prefersNurseryTimingForRomanizedMarathiButKeepsWaterManagementForCompoundQuestions() {
        var sow = new RetrievedChunk("s", "Timing", null, 0.67, List.of("nursery", "sowing"));
        var drain = new RetrievedChunk("w", "Water", null, 0.84, List.of("nursery", "drainage"));
        var service = new AdvisoryService(q -> List.of(drain, sow), null, 0.45);
        assertEquals(List.of(sow), service.retrieve(new AdvisoryRequest("Ropvatika kadhi suru karavi?", "mr", null)));
        assertEquals(List.of(drain, sow), service.retrieve(
                new AdvisoryRequest("When should I start the nursery and how much water?", "mr", null)));
    }

    @Test
    void changesOneFarmFieldAtATimeAndDoesNotBorrowAnotherSeasonOrDistrict() throws Exception {
        var model = mock(EmbeddingModel.class);
        when(model.embed(anyString())).thenReturn(new float[]{1, 0});
        var search = new PublicSummarySearch(model, 16);
        assertEquals(List.of(168, 169), pages(search, "धान", "नर्सरी", "खरीफ", "सतारा"));
        assertEquals(List.of(175, 176), pages(search, "धान", "नर्सरी", "खरीफ", "पालघर"));
        assertEquals(List.of(), pages(search, "धान", "नर्सरी", "रबी", "सतारा"));
        assertEquals(List.of(), pages(search, "गेहूँ", "नर्सरी", "खरीफ", "सतारा"));
        assertEquals(List.of(168, 169), pages(search, "धान", "रोपाई", "खरीफ", "सतारा"));
        // Stage changes ranking input. It is not a hard exclusion by metadata.
        verify(model, atLeastOnce()).embed("rice कब शुरू करें? nursery");
        verify(model).embed("rice कब शुरू करें? transplanting");
    }

    private static List<Integer> pages(AdvisorySearch search, String crop, String stage, String season, String district) {
        var query = new AdvisoryRequest("कब शुरू करें?", "hi", new AdvisoryContext(crop, stage, season, district));
        return MultilingualQueries.retrieve(query, search, 0.45).stream()
                .map(hit -> hit.citation().page()).distinct().toList();
    }
}

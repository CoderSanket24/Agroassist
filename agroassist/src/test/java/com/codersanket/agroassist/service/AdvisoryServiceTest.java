package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class AdvisoryServiceTest {

    @Test
    void keepsAtlasKeysOutOfThePromptAndMapsOnlyCitedPassagesBackToSources() {
        String first = "a1".repeat(32);
        String second = "b2".repeat(32);
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> {
            assertFalse(prompt.contains(first));
            assertFalse(prompt.contains(second));
            assertFalse(prompt.contains("source-1"));
            assertTrue(prompt.contains("\"chunkId\":\"ref_2\""));
            return """
                    {"answer":"Inspect the leaves [ref_2]. Keep IR64 and NPK 10-26-26.",
                     "whyThisAdvice":"Based on ref_2, look for spots.",
                     "citedChunkIds":["ref_2"],"needsMoreContext":false}
                    """;
        }, null);
        var service = new AdvisoryService(request -> List.of(chunk(first, 0.94), chunk(second, 0.72)), client, 0.45);
        var result = service.answer(new AdvisoryRequest("What should I check?", "en", null));
        assertEquals("Inspect the leaves. Keep IR64 and NPK 10-26-26.", result.answer());
        assertEquals("Based on the cited source, look for spots.", result.whyThisAdvice());
        assertEquals(1, result.citations().size());
        assertEquals("Tomato guide", result.citations().getFirst().title());
        assertEquals(0.72, result.confidence().score());
    }

    @Test
    void removesOnlyInternalMarkersFromProseAndKeepsCitationMetadata() {
        String key = "ab12".repeat(16);
        var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                {"answer":"Inspect IR64 [source: %s]. Check pH 6.5 (ref_1).",
                 "whyThisAdvice":"The guide [ref_1, ref_1] describes IR64.",
                 "citedChunkIds":["ref_1"],"needsMoreContext":false}
                """.formatted(key), null);
        var service = new AdvisoryService(request -> List.of(chunk(key, 0.8)), client, 0.45);
        var result = service.answer(new AdvisoryRequest("Question", "en", null));
        assertEquals("Inspect IR64. Check pH 6.5.", result.answer());
        assertEquals("The guide describes IR64.", result.whyThisAdvice());
        assertEquals("https://example.org/guide", result.citations().getFirst().url());
    }

    @Test
    void rejectsMixedOrUnknownPromptReferencesEvenWhenTheModelGuessesAnAtlasKey() {
        String key = "a1".repeat(32);
        for (String unknown : List.of("ref_3", key)) {
            var client = new AdvisoryAnswerClient(new ObjectMapper(), (instructions, prompt) -> """
                    {"answer":"Unverified.","whyThisAdvice":"Unverified.",
                     "citedChunkIds":["ref_1","%s"],"needsMoreContext":false}
                    """.formatted(unknown), null);
            var service = new AdvisoryService(request -> List.of(chunk(key, 0.88)), client, 0.45);
            var result = service.answer(new AdvisoryRequest("Question", "en", null));
            assertTrue(result.needsMoreContext());
            assertTrue(result.citations().isEmpty());
            assertFalse(result.answer().contains("Unverified"));
        }
    }

    @Test
    void abstainsWhenAllRetrievedChunksAreBelowThreshold() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any()))
                .thenReturn(List.of(chunk("chunk-1", 0.44)));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest(
                "leaf spots", "mr", new AdvisoryContext("tomato", "flowering", "kharif", "Nashik")));

        assertEquals("mr", response.language());
        assertTrue(response.needsMoreContext());
        assertTrue(response.citations().isEmpty());
        assertEquals(0.0, response.confidence().score());
        verify(client, never()).generate(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void returnsOnlyRetrievedCitationsAndRetrievalConfidence() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        RetrievedChunk retrieved = chunk("chunk-1", 0.82);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(retrieved));
        when(client.generate(org.mockito.ArgumentMatchers.eq("leaf spots"),
                org.mockito.ArgumentMatchers.eq("en"), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.eq(List.of(retrieved))))
                .thenReturn(new AdvisoryAnswerClient.GeneratedAdvisory(
                        "Inspect the lower leaves.", "The cited guide describes these symptoms.",
                        List.of("chunk-1"), false));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest(
                "leaf spots", "en", new AdvisoryContext("tomato", "flowering", null, null)));

        assertEquals("Inspect the lower leaves.", response.answer());
        assertEquals("The cited guide describes these symptoms.", response.whyThisAdvice());
        assertEquals(1, response.citations().size());
        assertEquals("source-1", response.citations().getFirst().sourceId());
        assertEquals(0.82, response.confidence().score());
        assertEquals("high", response.confidence().level());
        assertTrue(!response.needsMoreContext());
        verify(vectorSearch).search(new AdvisoryRequest("leaf spots", "en",
                new AdvisoryContext("tomato", "flowering", null, null)));
    }

    @Test
    void replacesModelAnswerWhenItCitesUnknownChunks() {
        AtlasVectorSearchService vectorSearch = mock(AtlasVectorSearchService.class);
        AdvisoryAnswerClient client = mock(AdvisoryAnswerClient.class);
        RetrievedChunk retrieved = chunk("chunk-1", 0.82);
        when(vectorSearch.search(org.mockito.ArgumentMatchers.any())).thenReturn(List.of(retrieved));
        when(client.generate(org.mockito.ArgumentMatchers.eq("leaf spots"),
                org.mockito.ArgumentMatchers.eq("en"), org.mockito.ArgumentMatchers.anyMap(),
                org.mockito.ArgumentMatchers.eq(List.of(retrieved))))
                .thenReturn(new AdvisoryAnswerClient.GeneratedAdvisory(
                        "Use treatment X.", "Unverified source.", List.of("chunk-1", "invented-id"), false));
        AdvisoryService service = new AdvisoryService(vectorSearch, client, 0.45);

        AdvisoryResponse response = service.answer(new AdvisoryRequest("leaf spots", null, null));

        assertTrue(response.needsMoreContext());
        assertTrue(response.citations().isEmpty());
        assertTrue(response.answer().contains("could not find enough"));
        assertTrue(response.whyThisAdvice().contains("could not be tied"));
    }

    private static RetrievedChunk chunk(String id, double score) {
        AdvisoryCitation citation = new AdvisoryCitation(
                "source-1", "Tomato guide", "ICAR", "https://example.org/guide", 4, "Leaf symptoms", false);
        return new RetrievedChunk(id, "Leaf symptoms", citation, score);
    }
}

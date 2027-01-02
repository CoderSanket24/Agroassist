package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.*;

import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MultilingualQueriesTest {
    @Test
    void preservesEnglishAndDoesNotRetryJustBecauseOutputIsMarathi() {
        var q = new AdvisoryRequest("Tell us when to sow.", "mr", null);
        var calls = new ArrayList<AdvisoryRequest>();
        MultilingualQueries.retrieve(q, r -> { calls.add(r); return List.of(); }, 0.45);
        assertEquals(List.of(q), calls);
    }

    @Test
    void normalizesContextIndependentlyOfOutputLanguageAndKeepsOriginalQuestion() {
        var context = new AdvisoryContext(" प्याज़ ", "बुवाई", "रबी", "नासिक");
        var q = new AdvisoryRequest("प्याज की सिंचाई कब करें?", "en", context);
        var calls = new ArrayList<AdvisoryRequest>();
        MultilingualQueries.retrieve(q, r -> {
            calls.add(r);
            return List.of(new RetrievedChunk("a", "", null, 0.91));
        }, 0.45);
        assertEquals(List.of(new AdvisoryRequest(q.question(), "en",
                new AdvisoryContext("onion", "sowing", "rabi", "Nashik"))), calls);
        assertEquals(context, q.context());
    }

    @Test
    void recognizesInflectedRiceAndSpokenSowingVariantsWithoutChangingTheDraft() {
        for (String stage : List.of("पेरणी", "पेरनी")) {
            var q = new AdvisoryRequest("भाताची " + stage + " कधी करावी?", "mr", null);
            var calls = new ArrayList<AdvisoryRequest>();
            MultilingualQueries.retrieve(q, r -> { calls.add(r); return List.of(); }, 0.45);
            var context = new AdvisoryContext("rice", null, null, null);
            assertEquals(List.of(new AdvisoryRequest(q.question(), "mr", context),
                    new AdvisoryRequest(q.question() + " rice sowing", "mr", context)), calls);
        }
    }

    @Test
    void weakMatchRetriesOnceWithBoundedHintsKeepingNumbersAndUnknownDistrict() {
        var q = new AdvisoryRequest("कांदा पेरणी २० दिवस after rain?", "mr",
                new AdvisoryContext("kanda", null, "kharip", "Other"));
        var calls = new ArrayList<AdvisoryRequest>();
        var result = MultilingualQueries.retrieve(q, r -> {
            calls.add(r);
            return List.of(new RetrievedChunk("a", "", null, calls.size() == 1 ? 0.54 : 0.81));
        }, 0.45);
        assertEquals(2, calls.size());
        assertEquals(0.81, result.getFirst().score());
        assertTrue(calls.get(1).question().startsWith(q.question()));
        assertTrue(calls.get(1).question().contains("sowing"));
        assertEquals(new AdvisoryContext("onion", null, "kharif", "Other"), calls.get(1).context());
        assertEquals(calls.getFirst().context(), calls.getLast().context());
    }

    @Test
    void optionalRetryOutagePreservesUsableFirstPassButCannotHideATotalOutage() {
        var q = new AdvisoryRequest("सिंचाई कब करें?", "hi", null);
        var failure = new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        AdvisorySearch search = r -> {
            if (!q.equals(r)) throw failure;
            return List.of(new RetrievedChunk("a", "", null, 0.57));
        };
        assertEquals(0.57, MultilingualQueries.retrieve(q, search, 0.45).getFirst().score());
        assertSame(failure, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> MultilingualQueries.retrieve(q, search, 0.65)));
    }

    @Test
    void weakerRetryCannotReplaceFirstPassAndUnrecognizedCropIsNeverRemoved() {
        var q = new AdvisoryRequest("सिंचाई कब करें?", "hi", new AdvisoryContext("अनजान", null, null, null));
        var result = MultilingualQueries.retrieve(q, r -> {
            assertEquals(q.context(), r.context());
            return List.of(new RetrievedChunk("a", "", null, r.equals(q) ? 0.6 : 0.3));
        }, 0.45);
        assertEquals(0.6, result.getFirst().score());
    }
}

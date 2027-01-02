package com.codersanket.agroassist.service;

import static org.junit.jupiter.api.Assertions.*;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

class GeneralAdviceTest {
    private static final AdvisoryRequest WHEAT = new AdvisoryRequest("गेहूँ की खेती कब शुरू कर सकते हैं?", "hi",
            new AdvisoryContext("गेहूँ", null, "रबी", "नागपुर"));
    private static final String GENERAL = """
            {"answer":"समय स्थानीय मौसम पर निर्भर करता है।","whyThisAdvice":"मौसम देखें।",
             "citedChunkIds":[],"needsMoreContext":false}
            """;
    private static final String GAP = """
            {"answer":"","whyThisAdvice":"जानकारी नहीं है।","citedChunkIds":[],"needsMoreContext":true}
            """;

    private static AdvisoryService service(double score, AdvisoryAnswerClient.Model model) {
        var citation = new AdvisoryCitation("guide", "Guide", "KVK", null, 5, "Unrelated excerpt", false);
        return new AdvisoryService(q -> score == 0 ? List.of()
                : List.of(new RetrievedChunk("abc", "Unrelated excerpt", citation, score)),
                new AdvisoryAnswerClient(new ObjectMapper(), model, null), 0.45);
    }

    @Test
    void missingAndWeakEvidenceUseOriginalHindiAndContextWithoutInventingCitationsOrScores() {
        for (double score : List.of(0.0, 0.42)) {
            var calls = new AtomicInteger();
            var service = service(score, (instructions, prompt) -> {
                calls.incrementAndGet();
                assertTrue(instructions.contains("Hindi"));
                assertTrue(prompt.contains(WHEAT.question()) && prompt.contains("नागपुर"));
                assertFalse(prompt.contains("Unrelated excerpt"));
                return GENERAL;
            });
            var result = service.answerForAsk(WHEAT);
            assertTrue(result.generalAi());
            assertTrue(result.needsMoreContext());
            assertFalse(result.sourceOnly());
            assertTrue(result.citations().isEmpty());
            assertNull(result.confidence());
            assertTrue(result.whyThisAdvice().contains("गलत"));
            assertEquals("समय स्थानीय मौसम पर निर्भर करता है।", result.answer());
            assertFalse(service.answer(WHEAT).generalAi()); // Disease uses this path.
            assertFalse(service.evaluate(WHEAT, service.retrieve(WHEAT)).generalAi());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void explicitGapGetsOneIndependentAttemptWhileInvalidOrPartialCitationsDoNot() {
        for (var answer : List.of(GAP, GENERAL, GENERAL.replace("[]", "[\"ref_8\"]"),
                GENERAL.replace("[]", "[\"ref_1\"]").replace("false", "true"),
                GENERAL.replace("[]", "[\"ref_1\"]").replace("समय", "३ दिन"))) {
            var prompts = new ArrayList<String>();
            var response = service(0.85, (instructions, prompt) -> {
                prompts.add(prompt);
                return prompts.size() == 1 ? answer : GENERAL;
            }).answerForAsk(WHEAT);
            assertTrue(prompts.getFirst().contains("Unrelated excerpt"));
            assertEquals(answer.equals(GAP), response.generalAi());
            assertEquals(answer.equals(GAP) ? 2 : 1, prompts.size());
            if (response.generalAi()) assertFalse(prompts.getLast().contains("Unrelated excerpt"));
            if (answer.contains("ref_1") && answer.contains("true")) assertEquals(1, response.citations().size());
        }
    }

    @Test
    void noGeneralTreatmentOrUnrelatedChatAndNoMaskingRetrievalFailure() {
        for (String question : List.of("Wheat pesticide dose?", "कितनी दवा गेहूँ में डालूँ?", "गहू फवारणी कधी?",
                "गव्हाची बुरशीनाशक मात्रा", "Write a poem", "Which spray for wheat?", "wheat khat dose",
                "My missing wheat diary", "How to handle wheat rust?", "गव्हाची नोंद कोणत्या दिवशी केली?")) {
            var result = service(0, (i, p) -> fail("Should not call model")).answerForAsk(
                    new AdvisoryRequest(question, "en", null));
            assertFalse(result.generalAi());
        }
        var outage = new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        var failed = new AdvisoryService(q -> {throw outage;}, null, 0.45);
        assertSame(outage, assertThrows(ResponseStatusException.class, () -> failed.answerForAsk(WHEAT)));
    }

    @Test
    void unverifiedOutputFailsClosedOnBadLanguageClaimsNumbersCitationsOrOutage() {
        for (String answer : List.of(GENERAL.replace("[]", "[\"ref_1\"]"), GAP, "{}",
                GENERAL.replace("समय स्थानीय मौसम पर निर्भर करता है।", "Only English"),
                GENERAL.replace("समय", "ICAR के अनुसार समय"), GENERAL.replace("समय", "२० दिन"),
                GENERAL.replace("समय", "दवा डालें। समय"), GENERAL.replace("समय", "समय [ref_2]"))) {
            var response = service(0, (i, p) -> answer).answerForAsk(WHEAT);
            assertFalse(response.generalAi());
            assertTrue(response.needsMoreContext());
        }
        assertFalse(service(0, (i, p) -> GENERAL).answerForAsk(
                new AdvisoryRequest("When should I plant wheat?", "en", null)).generalAi());
        var down = service(0, (i, p) -> {throw new org.springframework.web.client.ResourceAccessException("offline");});
        assertFalse(down.answerForAsk(WHEAT).generalAi());
    }

    @Test
    void overSpecificGeneralAnswersGetOneFreshAttemptInTheRequestedLanguage() {
        for (var question : List.of(WHEAT, new AdvisoryRequest("गव्हाची पेरणी कधी करावी?", "mr", null),
                new AdvisoryRequest("When can I start farming wheat?", "en", null))) {
            String detail = switch (question.language()) {
                case "hi" -> "तापमान १० डिग्री हो।";
                case "mr" -> "तापमान १० अंश असावे.";
                default -> "The temperature should be around 10‑15 °C.";
            };
            String simple = switch (question.language()) {
                case "hi" -> "समय स्थानीय मौसम पर निर्भर करता है।";
                case "mr" -> "वेळ स्थानिक हवामानावर अवलंबून असते.";
                default -> "Timing depends on local conditions.";
            };
            var attempts = new ArrayList<String>();
            var result = service(0, (instructions, prompt) -> {
                attempts.add(instructions);
                assertTrue(prompt.contains(question.question()));
                if (question == WHEAT) assertTrue(prompt.contains("नागपुर"));
                assertFalse((prompt + instructions).contains(detail));
                return GENERAL.replace("समय स्थानीय मौसम पर निर्भर करता है।", attempts.size() == 1 ? detail : simple);
            }).answerForAsk(question);
            assertTrue(result.generalAi(), question.language());
            assertEquals(simple, result.answer());
            assertEquals(2, attempts.size());
            assertNotEquals(attempts.getFirst(), attempts.getLast());
            assertEquals(GeneralAdvice.warning(question.language()), result.whyThisAdvice());
            assertNull(result.confidence());
            assertTrue(result.citations().isEmpty());
        }
    }

    @Test
    void ordinaryHindiVerbsAreNotMarathiFertilizerRequests() {
        var question = new AdvisoryRequest("मौसम देखते हुए गेहूँ की खेती कब शुरू करें?", "hi", null);
        var result = service(0, (i, p) -> GENERAL.replace("समय स्थानीय मौसम पर निर्भर करता है।",
                "खेत की तैयारी को देखते हुए उचित समय चुनें।")).answerForAsk(question);
        assertTrue(result.generalAi());
        assertTrue(result.answer().contains("देखते"));
        for (String restricted : List.of("गव्हाला खत कधी द्यावे?", "गहू खते", "गव्हासाठी खताचा वापर",
                "गहू शेणखत कधी द्यावे?", "गव्हासाठी जैवखत")) {
            var response = service(0, (i, p) -> fail("Fertilizer advice needs sources"))
                    .answerForAsk(new AdvisoryRequest(restricted, "mr", null));
            assertFalse(response.generalAi());
        }
    }

    @Test
    void secondFailureStopsAndExplainsWhyTheAnswerWasWithheld() {
        var calls = new AtomicInteger();
        var response = service(0, (i, p) -> {
            assertTrue(calls.incrementAndGet() <= 2);
            return GENERAL.replace("समय", "२० दिन");
        }).answerForAsk(WHEAT);
        assertEquals(2, calls.get());
        assertFalse(response.generalAi());
        assertFalse(response.answer().contains("२०"));
        assertTrue(response.answer().contains("एआई"));
        assertTrue(response.citations().isEmpty());
    }

    @Test
    void refusalsCitationsAndUnsafeOutputCannotTriggerAnotherAttempt() {
        for (String first : List.of(GAP, GENERAL.replace("[]", "[\"ref_1\"]"),
                GENERAL.replace("समय", "स्रोत १"), GENERAL.replace("समय", "२० मिली दवा"))) {
            var calls = new AtomicInteger();
            var response = service(0, (i, p) -> calls.incrementAndGet() == 1 ? first : GENERAL)
                    .answerForAsk(WHEAT);
            assertFalse(response.generalAi());
            assertEquals(1, calls.get());
        }
    }

    @Test
    void providerFailureDoesNotAskForMoreSpecificWording() {
        var question = new AdvisoryRequest("When can I start farming wheat?", "en", null);
        var calls = new AtomicInteger();
        var response = service(0, (i, p) -> {
            calls.incrementAndGet();
            throw new org.springframework.web.client.ResourceAccessException("offline");
        }).answerForAsk(question);
        assertFalse(response.generalAi());
        assertEquals(1, calls.get());
        assertTrue(response.answer().contains("try again later"));
        assertFalse(response.answer().contains("more specific"));
    }

    @Test
    void detectsWheatWithoutManualFarmContextInRegionalAndMixedQuestions() {
        for (String question : List.of("गव्हाची पेरणी कधी?", "गेहूँ कब बोएँ?", "wheat कधी?", "gahu kadhi?",
                "When can I start growing wheat?")) {
            assertTrue(GeneralAdvice.eligible(new AdvisoryRequest(question, "mr", null)), question);
        }
    }
}

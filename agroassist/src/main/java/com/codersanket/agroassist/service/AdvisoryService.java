package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryConfidence;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AdvisoryService {
    private static final Logger log = LoggerFactory.getLogger(AdvisoryService.class);

    private static final String CONFIDENCE_BASIS =
            "Average similarity of the cited passages. This measures retrieval relevance, not the chance the advice is correct.";
    private static final String NO_MATCH_BASIS = "No verified citations were available to score.";

    private final AdvisorySearch vectorSearchService;
    private final AdvisoryAnswerClient answerClient;
    private final double minimumScore;

    public AdvisoryService(
            AdvisorySearch vectorSearchService,
            AdvisoryAnswerClient answerClient,
            @Value("${services.rag.minimum-score}") double minimumScore) {
        this.vectorSearchService = vectorSearchService;
        this.answerClient = answerClient;
        this.minimumScore = minimumScore;
    }

    public AdvisoryResponse answer(AdvisoryRequest request) {
        return answer(request, Mode.GROUNDED, retrieve(request));
    }

    public AdvisoryResponse answerForAsk(AdvisoryRequest request) {
        return answer(request, Mode.ASK, retrieve(request));
    }

    private enum Mode { ASK, GROUNDED, EVALUATION }

    List<RetrievedChunk> retrieve(AdvisoryRequest request) {
        var relevant = MultilingualQueries.retrieve(request, vectorSearchService, minimumScore).stream()
                .filter(chunk -> chunk.score() >= minimumScore)
                .toList();
        return MultilingualQueries.focus(request, relevant);
    }

    // Keep the comparison strictly grounded and count provider failures separately.
    AdvisoryResponse evaluate(AdvisoryRequest request, List<RetrievedChunk> relevant) {
        return answer(request, Mode.EVALUATION, relevant);
    }

    private AdvisoryResponse answer(AdvisoryRequest request, Mode mode, List<RetrievedChunk> relevant) {
        String language = request.language() == null ? "en" : request.language();
        AdvisoryContext context = request.context();
        if (relevant.isEmpty()) {
            return missingEvidence(request, language, mode);
        }

        AdvisoryAnswerClient.GeneratedAdvisory generated;
        try {
            generated = answerClient.generate(request.question(), language, toContextMap(context), relevant);
        } catch (ResponseStatusException failure) {
            // Only public summaries with an exact local translation can be shown as reading material.
            // Fail closed on invalid model citations, unsupported numbers or a weak retrieval.
            if (mode != Mode.EVALUATION && !"en".equals(language) && relevant.getFirst().score() >= 0.75
                    && failure.getCause() instanceof RestClientException cause
                    && !(cause instanceof RestClientResponseException http
                    && Set.of(401, 403, 404).contains(http.getStatusCode().value()))) {
                var first = relevant.getFirst();
                String translation = RegionalEvidence.translation(first, language);
                if (translation != null) return relatedPassage(language, first, translation);
            }
            throw failure;
        }
        if (generated.evidenceMissing()) return missingEvidence(request, language, mode);
        Set<String> retrievedIds = relevant.stream().map(RetrievedChunk::chunkId).collect(Collectors.toSet());
        Set<String> citedIds = Set.copyOf(generated.citedChunkIds());
        if (citedIds.isEmpty() || !retrievedIds.containsAll(citedIds)) {
            return noCitationResponse(language);
        }
        List<RetrievedChunk> citedChunks = relevant.stream()
                .filter(chunk -> citedIds.contains(chunk.chunkId()))
                .toList();

        List<AdvisoryCitation> citations = citedChunks.stream()
                .map(RetrievedChunk::citation)
                .toList();
        double score = citedChunks.stream().mapToDouble(RetrievedChunk::score).average().orElse(0.0);
        return new AdvisoryResponse(
                UUID.randomUUID(),
                generated.answer(),
                language,
                confidence(score, language),
                generated.whyThisAdvice(),
                citations,
                generated.needsMoreContext(), false, false);
    }

    private AdvisoryResponse missingEvidence(AdvisoryRequest request, String language, Mode mode) {
        if (mode == Mode.ASK && GeneralAdvice.eligible(request)) {
            try {
                String answer = answerClient.generalAnswer(request.question(), language, toContextMap(request.context()));
                if (answer != null) {
                    return new AdvisoryResponse(UUID.randomUUID(), answer, language, null,
                            GeneralAdvice.warning(language), List.of(), true, false, true);
                }
                return noEvidenceResponse(language, GeneralAdvice.withheld(language));
            } catch (ResponseStatusException unavailable) {
                var status = unavailable.getCause() instanceof RestClientResponseException http
                        ? http.getStatusCode() : unavailable.getStatusCode();
                log.warn("General answer unavailable (language={}, status={})", language, status.value());
                return noEvidenceResponse(language, GeneralAdvice.unavailable(language));
            }
        }
        return noEvidenceResponse(language);
    }

    static Map<String, String> toContextMap(AdvisoryContext context) {
        Map<String, String> values = new LinkedHashMap<>();
        if (context != null) {
            addIfPresent(values, "crop", context.crop());
            addIfPresent(values, "growthStage", context.growthStage());
            addIfPresent(values, "season", context.season());
            addIfPresent(values, "district", context.district());
        }
        return values;
    }

    private static void addIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value.trim());
        }
    }

    private AdvisoryConfidence confidence(double rawScore, String language) {
        double score = BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, rawScore)))
                .setScale(3, RoundingMode.HALF_UP)
                .doubleValue();
        String level = score < 0.55 ? "low" : score < 0.75 ? "medium" : "high";
        String basis = switch (language) {
            case "hi" -> "उद्धृत अंशों की औसत समानता। यह स्रोतों की प्रासंगिकता बताती है, सलाह के सही होने की संभावना नहीं।";
            case "mr" -> "उद्धृत उताऱ्यांमधील सरासरी साम्य. हे स्रोत किती संबंधित आहेत ते दाखवते, सल्ला बरोबर असण्याची शक्यता नाही.";
            default -> CONFIDENCE_BASIS;
        };
        return new AdvisoryConfidence(score, level, basis);
    }

    private AdvisoryResponse relatedPassage(String language, RetrievedChunk chunk, String translation) {
        boolean hindi = language.equals("hi");
        String label = hindi ? "केवल संबंधित स्रोत का अनुवाद" : "फक्त संबंधित स्रोताचा अनुवाद";
        String why = hindi
                ? "आपके सवाल का व्यक्तिगत जवाब उपलब्ध नहीं है। यह सबसे नज़दीकी स्रोत का सार है। स्थानीय कृषि अधिकारी से पुष्टि करें।"
                : "तुमच्या प्रश्नाचे वैयक्तिक उत्तर उपलब्ध नाही. हा सर्वाधिक जुळणाऱ्या स्रोताचा सारांश आहे. स्थानिक कृषी अधिकाऱ्यांकडून खात्री करा.";
        return new AdvisoryResponse(UUID.randomUUID(), label + "\n\n" + translation, language,
                confidence(chunk.score(), language), why, List.of(chunk.citation()), true, true, false);
    }

    private AdvisoryResponse noEvidenceResponse(String language) {
        String answer = switch (language) {
            case "hi" -> "उपलब्ध कृषि स्रोतों में इस प्रश्न का सुरक्षित उत्तर देने के लिए पर्याप्त प्रासंगिक जानकारी नहीं मिली। कृपया फसल और उसकी अवस्था बताएं।";
            case "mr" -> "उपलब्ध कृषी स्रोतांमध्ये या प्रश्नाचे सुरक्षित उत्तर देण्यासाठी पुरेशी संबंधित माहिती सापडली नाही. कृपया पीक आणि त्याची अवस्था सांगा.";
            default -> "I could not find enough evidence for this question. Try a more specific question or check the crop, stage, season and district.";
        };
        return noEvidenceResponse(language, answer);
    }

    private AdvisoryResponse noEvidenceResponse(String language, String answer) {
        String why = switch (language) {
            case "hi" -> "उपलब्ध स्रोतों में इस सवाल और आपके खेत की स्थिति के लिए पर्याप्त जानकारी नहीं थी।";
            case "mr" -> "या प्रश्नासाठी आणि तुमच्या शेताच्या परिस्थितीसाठी उपलब्ध स्रोतांमध्ये पुरेशी माहिती नव्हती.";
            default -> "The available passages did not answer this question for the given farm context.";
        };
        return new AdvisoryResponse(UUID.randomUUID(), answer, language,
                new AdvisoryConfidence(0.0, "low", switch (language) {
                    case "hi" -> "आकलन के लिए कोई सत्यापित स्रोत नहीं मिला।";
                    case "mr" -> "गुणांकनासाठी पडताळलेले स्रोत मिळाले नाहीत.";
                    default -> NO_MATCH_BASIS;
                }), why, List.of(), true, false, false);
    }

    private AdvisoryResponse noCitationResponse(String language) {
        AdvisoryResponse response = noEvidenceResponse(language);
        String explanation = switch (language) {
            case "hi" -> "मॉडल के उत्तर को उपलब्ध स्रोतों से नहीं जोड़ा जा सका, इसलिए उसे दिखाया नहीं गया।";
            case "mr" -> "मॉडेलचे उत्तर उपलब्ध स्रोतांशी जोडता आले नाही, म्हणून ते दाखवले नाही.";
            default -> "The generated answer could not be tied to the retrieved sources, so it was not shown.";
        };
        return new AdvisoryResponse(response.advisoryId(), response.answer(), response.language(),
                response.confidence(), explanation, response.citations(), true, false, false);
    }
}

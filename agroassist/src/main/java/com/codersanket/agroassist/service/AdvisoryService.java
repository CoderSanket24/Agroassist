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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class AdvisoryService {

    private static final String CONFIDENCE_BASIS =
            "Mean Atlas similarity of the cited passages; this is a retrieval signal, not a calibrated probability.";

    private final AtlasVectorSearchService vectorSearchService;
    private final GeminiAnswerClient geminiAnswerClient;
    private final double minimumScore;

    public AdvisoryService(
            AtlasVectorSearchService vectorSearchService,
            GeminiAnswerClient geminiAnswerClient,
            @Value("${services.rag.minimum-score}") double minimumScore) {
        this.vectorSearchService = vectorSearchService;
        this.geminiAnswerClient = geminiAnswerClient;
        this.minimumScore = minimumScore;
    }

    public AdvisoryResponse answer(AdvisoryRequest request) {
        String language = request.language() == null ? "en" : request.language();
        AdvisoryContext context = request.context();
        String crop = context == null ? null : context.crop();
        List<RetrievedChunk> retrieved = vectorSearchService.search(request.question(), crop);
        List<RetrievedChunk> relevant = retrieved.stream()
                .filter(chunk -> chunk.score() >= minimumScore)
                .toList();

        if (relevant.isEmpty()) {
            return noEvidenceResponse(language);
        }

        GeminiAnswerClient.GeneratedAdvisory generated = geminiAnswerClient.generate(
                request.question(), language, toContextMap(context), relevant);
        Set<String> retrievedIds = relevant.stream().map(RetrievedChunk::chunkId).collect(Collectors.toSet());
        Set<String> citedIds = generated.citedChunkIds().stream()
                .filter(retrievedIds::contains)
                .collect(Collectors.toSet());
        List<RetrievedChunk> citedChunks = relevant.stream()
                .filter(chunk -> citedIds.contains(chunk.chunkId()))
                .toList();

        if (citedChunks.isEmpty()) {
            return noCitationResponse(language);
        }

        List<AdvisoryCitation> citations = citedChunks.stream()
                .map(RetrievedChunk::citation)
                .toList();
        double score = citedChunks.stream().mapToDouble(RetrievedChunk::score).average().orElse(0.0);
        return new AdvisoryResponse(
                UUID.randomUUID(),
                generated.answer(),
                language,
                confidence(score),
                generated.whyThisAdvice(),
                citations,
                generated.needsMoreContext());
    }

    private Map<String, String> toContextMap(AdvisoryContext context) {
        Map<String, String> values = new LinkedHashMap<>();
        if (context != null) {
            addIfPresent(values, "crop", context.crop());
            addIfPresent(values, "growthStage", context.growthStage());
            addIfPresent(values, "season", context.season());
            addIfPresent(values, "district", context.district());
        }
        return values;
    }

    private void addIfPresent(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value.trim());
        }
    }

    private AdvisoryConfidence confidence(double rawScore) {
        double score = BigDecimal.valueOf(Math.max(0.0, Math.min(1.0, rawScore)))
                .setScale(3, RoundingMode.HALF_UP)
                .doubleValue();
        String level = score < 0.55 ? "low" : score < 0.75 ? "medium" : "high";
        return new AdvisoryConfidence(score, level, CONFIDENCE_BASIS);
    }

    private AdvisoryResponse noEvidenceResponse(String language) {
        String answer = switch (language) {
            case "hi" -> "उपलब्ध कृषि स्रोतों में इस प्रश्न का सुरक्षित उत्तर देने के लिए पर्याप्त प्रासंगिक जानकारी नहीं मिली। कृपया फसल और उसकी अवस्था बताएं।";
            case "mr" -> "उपलब्ध कृषी स्रोतांमध्ये या प्रश्नाचे सुरक्षित उत्तर देण्यासाठी पुरेशी संबंधित माहिती सापडली नाही. कृपया पीक आणि त्याची अवस्था सांगा.";
            default -> "I could not find enough relevant agricultural source material to answer safely. Please add the crop and its growth stage.";
        };
        String why = switch (language) {
            case "hi" -> "कोई भी प्राप्त स्रोत अंश प्रासंगिकता सीमा तक नहीं पहुंचा, इसलिए सलाह नहीं बनाई गई।";
            case "mr" -> "मिळालेल्या स्रोतांपैकी कोणताही आवश्यक संबंधितता मर्यादेपर्यंत पोहोचला नाही, म्हणून सल्ला तयार केला नाही.";
            default -> "No retrieved source passage met the relevance threshold, so no recommendation was generated.";
        };
        return new AdvisoryResponse(UUID.randomUUID(), answer, language,
                new AdvisoryConfidence(0.0, "low", CONFIDENCE_BASIS), why, List.of(), true);
    }

    private AdvisoryResponse noCitationResponse(String language) {
        AdvisoryResponse response = noEvidenceResponse(language);
        String explanation = switch (language) {
            case "hi" -> "मॉडल के उत्तर को उपलब्ध स्रोतों से नहीं जोड़ा जा सका, इसलिए उसे दिखाया नहीं गया।";
            case "mr" -> "मॉडेलचे उत्तर उपलब्ध स्रोतांशी जोडता आले नाही, म्हणून ते दाखवले नाही.";
            default -> "The generated answer could not be tied to the retrieved sources, so it was not shown.";
        };
        return new AdvisoryResponse(response.advisoryId(), response.answer(), response.language(),
                response.confidence(), explanation, response.citations(), true);
    }
}

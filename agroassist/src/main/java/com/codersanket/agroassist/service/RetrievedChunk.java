package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import java.util.List;

public record RetrievedChunk(String chunkId, String text, AdvisoryCitation citation, double score, List<String> topics) {
    public RetrievedChunk(String chunkId, String text, AdvisoryCitation citation, double score) {
        this(chunkId, text, citation, score, List.of());
    }
}

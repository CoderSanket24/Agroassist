package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;

public record RetrievedChunk(String chunkId, String text, AdvisoryCitation citation, double score) {
}

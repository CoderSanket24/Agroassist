package com.codersanket.agroassist.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Slf4j
public class KnowledgeIngestionService {
    private final VectorStore vectorStore;

    public void ingestText(String content, String crop, String category, String language) {
        log.info("🌿 Ingesting agricultural knowledge for Crop: [{}], Category: [{}], Language: [{}]", crop, category, language);

        // 1. Create document with agricultural metadata
        Document rawDoc = new Document(content, Map.of(
                "crop", crop,
                "category", category,
                "language", language
        ));

        // 2. Split document into manageable token chunks
        TokenTextSplitter splitter = TokenTextSplitter.builder()
                .withChunkSize(800)
                .withMinChunkSizeChars(350)
                .build();
        List<Document> chunks = splitter.apply(List.of(rawDoc));

        log.info("✂️ Created {} chunk(s). Storing vectors in MongoDB Atlas...", chunks.size());

        // 3. Persist embeddings via VectorStore
        vectorStore.add(chunks);

        log.info("✅ Successfully stored vectors in MongoDB Atlas collection 'knowledge_chunks'.");
    }
}

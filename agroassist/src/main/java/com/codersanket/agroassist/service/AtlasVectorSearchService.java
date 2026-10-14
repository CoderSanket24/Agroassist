package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.bson.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AtlasVectorSearchService {

    private final MongoClient mongoClient;
    private final EmbeddingModel embeddingModel;
    private final String databaseName;
    private final String collectionName;
    private final String indexName;
    private final int topK;
    private final int vectorDimensions;

    public AtlasVectorSearchService(
            MongoClient mongoClient,
            @Lazy EmbeddingModel embeddingModel,
            @Value("${services.rag.database}") String databaseName,
            @Value("${services.rag.collection}") String collectionName,
            @Value("${services.rag.vector-index}") String indexName,
            @Value("${services.rag.top-k}") int topK,
            @Value("${services.rag.vector-dimensions}") int vectorDimensions) {
        this.mongoClient = mongoClient;
        this.embeddingModel = embeddingModel;
        this.databaseName = databaseName;
        this.collectionName = collectionName;
        this.indexName = indexName;
        this.topK = topK;
        this.vectorDimensions = vectorDimensions;
    }

    public List<RetrievedChunk> search(String query, String crop) {
        float[] embedding;
        try {
            embedding = embeddingModel.embed(query);
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The local query embedding model is unavailable", exception);
        }
        if (embedding == null || embedding.length != vectorDimensions) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The query embedding dimensions do not match the knowledge-base index");
        }

        List<Double> queryVector = new ArrayList<>(embedding.length);
        for (float value : embedding) {
            queryVector.add((double) value);
        }

        Document vectorStage = new Document("index", indexName)
                .append("path", "embedding")
                .append("queryVector", queryVector)
                .append("numCandidates", Math.max(topK * 20, 100))
                .append("limit", topK);
        if (crop != null && !crop.isBlank()) {
            vectorStage.append("filter", new Document("metadata.crops",
                    new Document("$eq", crop.trim().toLowerCase(Locale.ROOT))));
        }

        List<Document> pipeline = List.of(
                new Document("$vectorSearch", vectorStage),
                new Document("$project", new Document("text", 1)
                        .append("metadata", 1)
                        .append("score", new Document("$meta", "vectorSearchScore"))));

        try {
            MongoCollection<Document> collection = mongoClient.getDatabase(databaseName)
                    .getCollection(collectionName);
            List<RetrievedChunk> chunks = new ArrayList<>();
            for (Document result : collection.aggregate(pipeline)) {
                Document metadata = result.get("metadata", Document.class);
                if (metadata == null) {
                    continue;
                }

                String chunkId = result.getString("_id");
                String text = result.getString("text");
                if (chunkId == null || text == null || text.isBlank()) {
                    continue;
                }
                Number rawScore = result.get("score", Number.class);
                double score = rawScore == null ? 0.0 : Math.max(0.0, Math.min(1.0, rawScore.doubleValue()));
                Number rawPage = metadata.get("page", Number.class);
                AdvisoryCitation citation = new AdvisoryCitation(
                        metadata.getString("sourceId"),
                        metadata.getString("title"),
                        metadata.getString("organization"),
                        metadata.getString("url"),
                        rawPage == null ? null : rawPage.intValue(),
                        text);
                chunks.add(new RetrievedChunk(chunkId, text, citation, score));
            }
            return chunks;
        } catch (MongoException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The agricultural knowledge index is unavailable; check Atlas connectivity and index readiness",
                    exception);
        }
    }
}

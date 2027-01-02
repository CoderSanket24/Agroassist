package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryContext;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoCollection;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.bson.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AtlasVectorSearchService implements AdvisorySearch {

    private static final Pattern SOIL_TEST = Pattern.compile(
            "\\b(soil (health cards?|test(s|ing)?|sampl(e|ing))|shc)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DROUGHT = Pattern.compile(
            "\\b(drought|dry spell|dry period|rainless|rainfall deficit|water (stress|shortage|scarcity)|"
                    + "(delayed|late|failed|no|poor) (rain\\w*|monsoon)|monsoon delay\\w*|protective irrigation)\\b",
            Pattern.CASE_INSENSITIVE);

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

    record Query(String text, String crop, boolean soilTest, boolean drought) {}

    static Query queryFor(AdvisoryRequest request) {
        AdvisoryContext context = request.context();
        String crop = normalizeCrop(context == null ? null : context.crop());
        String query = request.question().trim();
        if (!crop.isEmpty() && !query.toLowerCase(Locale.ROOT).contains(crop)) query = crop + " " + query;
        if (context != null && context.growthStage() != null && !context.growthStage().isBlank()) {
            query += " " + context.growthStage().trim();
        }
        return new Query(query, crop, SOIL_TEST.matcher(request.question()).find(), DROUGHT.matcher(query).find());
    }

    @Override
    public List<RetrievedChunk> search(AdvisoryRequest request) {
        var query = queryFor(request);
        float[] embedding;
        try {
            embedding = embeddingModel.embed(query.text());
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

        // Overfetch before the page and local-context checks. The existing Atlas index
        // already supports crop and topic filters, without any migration.
        int candidates = Math.min(500, topK * 20);
        Document vectorStage = new Document("index", indexName)
                .append("path", "embedding")
                .append("queryVector", queryVector)
                .append("numCandidates", Math.min(candidates * 20, 10000))
                .append("limit", candidates);
        if (query.soilTest()) {
            // A soil test applies to the holding even if a farmer supplies a crop.
            vectorStage.append("filter", new Document("metadata.topics", "soil-testing"));
        } else if (!query.crop().isEmpty()) {
            vectorStage.append("filter", new Document("metadata.crops", query.crop()));
        }

        Document eligible = new Document("metadata.advisoryEligible", new Document("$ne", false));
        if (!query.drought()) {
            eligible.append("metadata.topics", new Document("$ne", "drought"));
        }
        List<Document> pipeline = List.of(
                new Document("$vectorSearch", vectorStage),
                new Document("$match", eligible),
                new Document("$project", new Document("text", 1)
                        .append("metadata", 1)
                        .append("score", new Document("$meta", "vectorSearchScore"))));

        try {
            MongoCollection<Document> collection = mongoClient.getDatabase(databaseName)
                    .getCollection(collectionName);
            List<RetrievedChunk> chunks = new ArrayList<>();
            for (Document result : collection.aggregate(pipeline)) {
                Document metadata = result.get("metadata", Document.class);
                if (metadata == null || !matchesContext(metadata, request.context())) {
                    continue;
                }

                String chunkId = result.getString("_id");
                String text = result.getString("text");
                if (chunkId == null || text == null || text.isBlank()) {
                    continue;
                }
                text = cleanPassage(text);
                if (text.isBlank()) continue;
                Number rawScore = result.get("score", Number.class);
                double score = rawScore == null ? 0.0 : Math.max(0.0, Math.min(1.0, rawScore.doubleValue()));
                Number rawPage = metadata.get("page", Number.class);
                AdvisoryCitation citation = new AdvisoryCitation(
                        metadata.getString("sourceId"),
                        metadata.getString("title"),
                        metadata.getString("organization"),
                        metadata.getString("url"),
                        rawPage == null ? null : rawPage.intValue(),
                        text,
                        metadata.getBoolean("summary", false));
                chunks.add(new RetrievedChunk(chunkId, text, citation, score,
                        metadata.getList("topics", String.class, List.of())));
                if (chunks.size() == topK) break;
            }
            return chunks;
        } catch (MongoException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "The agricultural knowledge index is unavailable; check Atlas connectivity and index readiness",
                    exception);
        }
    }

    static String normalizeCrop(String crop) {
        if (crop == null) return "";
        return switch (crop.trim().toLowerCase(Locale.ROOT)) {
            case "paddy" -> "rice";
            case "corn" -> "maize";
            case "chickpea" -> "gram";
            case "peanut" -> "groundnut";
            case "soyabean" -> "soybean";
            default -> crop.trim().toLowerCase(Locale.ROOT);
        };
    }

    static boolean matchesContext(Document metadata, AdvisoryContext context) {
        if (context == null) return true;
        List<String> districts = metadata.getList("districts", String.class, List.of());
        if (!districts.isEmpty() && context.district() != null && !context.district().isBlank()
                && districts.stream().noneMatch(context.district().trim()::equalsIgnoreCase)) {
            return false;
        }
        String season = metadata.getString("season");
        if (season == null || context.season() == null || context.season().isBlank()) return true;
        String requested = switch (context.season().trim().toLowerCase(Locale.ROOT)) {
            case "rainy", "rainy season", "monsoon", "kharif" -> "kharif";
            case "winter", "rabi" -> "rabi";
            case "summer", "zaid" -> "zaid";
            default -> context.season().trim();
        };
        return season.equalsIgnoreCase(requested);
    }

    static String cleanPassage(String text) {
        return text.replaceFirst("^\\s*\\d+\\s*\\|\\s*P r a c t i c a l[^\\r\\n]*"
                        + "(?:\\s+c r o p s[^\\r\\n]*)?", "")
                .replaceFirst("^\\s*(?:Bhumi Publishing, India|Plant Pathology and Disease Management "
                        + "\\(ISBN:[^)]*\\))\\s*\\d+\\s+", "")
                .replaceAll("\\s+", " ").trim();
    }
}

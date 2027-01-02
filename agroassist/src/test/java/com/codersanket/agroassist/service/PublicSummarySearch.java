package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryCitation;
import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.bson.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import tools.jackson.databind.ObjectMapper;

/** Exact local cosine search over the four versioned public summary files only. */
final class PublicSummarySearch implements AdvisorySearch {
    private static final List<String> SOURCES = List.of("icar-kharif-2025-maharashtra",
            "crida-raigad-contingency", "kvk-nashik-onion-trial", "goi-soil-health-card");
    private record Passage(String id, Document tags, AdvisoryCitation citation, float[] vector) {}
    private final List<Passage> passages = new ArrayList<>();
    private final EmbeddingModel model;
    private final int topK;

    PublicSummarySearch(EmbeddingModel model, int topK) throws IOException {
        this.model = model;
        this.topK = topK;
        var json = new ObjectMapper();
        Path dir = Path.of("../knowledge-base");
        var sources = json.readTree(dir.resolve("sources.json").toFile());
        for (String id : SOURCES) {
            var source = sources.values().stream().filter(s -> id.equals(s.path("sourceId").asString()))
                    .findFirst().orElseThrow();
            String rows = Files.readString(dir.resolve("documents").resolve(id + ".json"));
            int index = 0;
            for (var row : json.readTree(rows)) {
                var tags = Document.parse(row.toString());
                String text = tags.getString("text");
                int page = tags.getInteger("page");
                var citation = new AdvisoryCitation(id, source.path("title").asString(),
                        source.path("organization").asString(), source.path("url").asString() + "#page=" + page,
                        page, text, true);
                passages.add(new Passage(id + "-" + index++, tags, citation, model.embed(text)));
            }
        }
    }

    @Override
    public List<RetrievedChunk> search(AdvisoryRequest request) {
        var query = AtlasVectorSearchService.queryFor(request);
        float[] vector = model.embed(query.text());
        var results = new ArrayList<RetrievedChunk>();
        for (var p : passages) {
            var topics = p.tags().getList("topics", String.class);
            var crops = p.tags().getList("crops", String.class);
            if (query.soilTest() ? !topics.contains("soil-testing")
                    : !query.crop().isEmpty() && !crops.contains(query.crop())) continue;
            if (!query.drought() && topics.contains("drought")) continue;
            if (!AtlasVectorSearchService.matchesContext(p.tags(), request.context())) continue;
            results.add(new RetrievedChunk(p.id(), p.citation().excerpt(), p.citation(), score(vector, p.vector()), topics));
        }
        return results.stream().sorted(Comparator.comparingDouble(RetrievedChunk::score).reversed()).limit(topK).toList();
    }

    static double score(float[] a, float[] b) {
        if (a.length != b.length) throw new IllegalArgumentException("Embedding dimensions differ");
        double dot = 0, aa = 0, bb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += (double) a[i] * b[i];
            aa += (double) a[i] * a[i];
            bb += (double) b[i] * b[i];
        }
        if (aa == 0 || bb == 0) throw new IllegalArgumentException("Empty embedding");
        return Math.clamp((1 + dot / Math.sqrt(aa * bb)) / 2, 0.0, 1.0);
    }
}

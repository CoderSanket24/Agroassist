package com.codersanket.agroassist.runner;

import com.codersanket.agroassist.service.KnowledgeIngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class VectorTestRunner implements CommandLineRunner {

    private final KnowledgeIngestionService ingestionService;
    private final VectorStore vectorStore;

    @Override
    public void run(String... args) {
        log.info(ModelService.ListModels);
        log.info("🌾 Starting Phase 2 Vector Ingestion & Similarity Search Test...");

        // 1. Sample agricultural domain advisories
        String tomatoAdvisory = """
                Tomato Early Blight is caused by the fungus Alternaria solani. 
                Symptoms include dark brown spots with concentric rings (target boards) forming on older lower leaves first.
                Prevention and Treatment:
                1. Practice 3-year crop rotation avoiding Solanaceae family plants.
                2. Spray Mancozeb 75% WP @ 2g/liter or Copper Oxychloride 50% WP @ 3g/liter at 10-15 day intervals.
                3. Ensure drip irrigation to prevent water splashing on foliage.
                """;

        String wheatAdvisory = """
                Yellow Rust (Stripe Rust) in Wheat is caused by Puccinia striiformis.
                Symptoms include yellow-orange pustules arranged in linear stripes on the leaf blades.
                Treatment:
                1. Spray Propiconazole 25% EC (Tilt) @ 1 ml per liter of water or Tebuconazole.
                2. Avoid excessive nitrogen fertilizer usage, which favors rust development.
                """;

        // 2. Ingest documents into Atlas Vector Store
        ingestionService.ingestText(tomatoAdvisory, "Tomato", "Disease Management", "en");
        ingestionService.ingestText(wheatAdvisory, "Wheat", "Disease Management", "en");

        // 3. Query the vector store
        String query = "What chemical spray should I use for brown target spots on tomato leaves?";
        log.info("🔎 Querying Atlas Vector Store: '{}'", query);

        List<Document> results = vectorStore.similaritySearch(
                SearchRequest.builder()
                        .query(query)
                        .topK(2)
                        .build()
        );

        log.info("🎯 Top {} Vector Search Results Retrieved from MongoDB Atlas:", results.size());
        for (int i = 0; i < results.size(); i++) {
            Document doc = results.get(i);
            log.info("--- [Result #{}] Metadata: {} ---", (i + 1), doc.getMetadata());
            log.info("Content: {}", doc.getText().trim());
        }
    }
}
package com.codersanket.agroassist.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.ai.transformers.TransformersEmbeddingModel;
import org.springframework.core.io.FileSystemResource;

final class CachedModel {
    private CachedModel() {}

    static TransformersEmbeddingModel open() throws Exception {
        var model = new TransformersEmbeddingModel();
        var cache = Path.of(System.getenv().getOrDefault("RAG_MODEL_CACHE_DIR", "./.cache/agroassist-embedding-model"));
        model.setModelResource(cachedFile(cache, "model.onnx"));
        model.setTokenizerResource(cachedFile(cache, "tokenizer.json"));
        model.setDisableCaching(true);
        model.afterPropertiesSet();
        return model;
    }

    private static FileSystemResource cachedFile(Path cache, String name) throws IOException {
        try (var files = Files.walk(cache)) {
            var matches = files.filter(path -> path.getFileName().toString().equals(name)).toList();
            if (matches.size() != 1) throw new IOException("Expected exactly one " + name + " in " + cache);
            return new FileSystemResource(matches.getFirst());
        }
    }
}

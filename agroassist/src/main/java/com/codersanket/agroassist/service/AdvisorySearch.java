package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import java.util.List;

@FunctionalInterface
public interface AdvisorySearch {
    List<RetrievedChunk> search(AdvisoryRequest request);
}

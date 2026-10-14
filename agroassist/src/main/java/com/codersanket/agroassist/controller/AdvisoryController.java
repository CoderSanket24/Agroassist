package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.AdvisoryRequest;
import com.codersanket.agroassist.dto.AdvisoryResponse;
import com.codersanket.agroassist.service.AdvisoryService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/advisories")
public class AdvisoryController {

    private final AdvisoryService advisoryService;

    public AdvisoryController(AdvisoryService advisoryService) {
        this.advisoryService = advisoryService;
    }

    @PostMapping
    public AdvisoryResponse ask(@Valid @RequestBody AdvisoryRequest request) {
        return advisoryService.answer(request);
    }
}

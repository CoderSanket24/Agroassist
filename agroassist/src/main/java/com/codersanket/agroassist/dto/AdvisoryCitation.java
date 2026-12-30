package com.codersanket.agroassist.dto;

public record AdvisoryCitation(
        String sourceId,
        String title,
        String organization,
        String url,
        Integer page,
        String excerpt,
        boolean summary) {
}

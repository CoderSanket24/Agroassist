package com.codersanket.agroassist.dto;

import java.util.UUID;

public record AuthResponse(UUID farmerId, String name, String accessToken, String tokenType, String preferredLanguage) {
}

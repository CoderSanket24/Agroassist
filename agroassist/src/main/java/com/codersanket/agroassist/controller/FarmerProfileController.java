package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.FarmerProfileResponse;
import com.codersanket.agroassist.dto.FarmerProfileUpdateRequest;
import com.codersanket.agroassist.service.FarmerProfileService;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/farmers/me")
public class FarmerProfileController {

    private final FarmerProfileService profileService;

    public FarmerProfileController(FarmerProfileService profileService) {
        this.profileService = profileService;
    }

    @GetMapping
    public FarmerProfileResponse getProfile(@AuthenticationPrincipal Jwt jwt) {
        return profileService.getProfile(jwt.getSubject());
    }

    @PatchMapping
    public FarmerProfileResponse updateProfile(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody FarmerProfileUpdateRequest request) {
        return profileService.updateProfile(jwt.getSubject(), request);
    }
}

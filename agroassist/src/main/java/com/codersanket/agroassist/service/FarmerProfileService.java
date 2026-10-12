package com.codersanket.agroassist.service;

import com.codersanket.agroassist.dto.FarmerProfileResponse;
import com.codersanket.agroassist.dto.FarmerProfileUpdateRequest;
import com.codersanket.agroassist.entity.User;
import com.codersanket.agroassist.repository.UserRepository;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class FarmerProfileService {

    private final UserRepository userRepository;

    public FarmerProfileService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional(readOnly = true)
    public FarmerProfileResponse getProfile(String subject) {
        return toResponse(findFarmer(subject));
    }

    @Transactional
    public FarmerProfileResponse updateProfile(String subject, FarmerProfileUpdateRequest request) {
        User farmer = findFarmer(subject);
        if (request.name() != null) {
            farmer.setName(request.name().trim());
        }
        if (request.district() != null) {
            farmer.setDistrict(request.district().isBlank() ? null : request.district().trim());
        }
        if (request.preferredLanguage() != null) {
            farmer.setPreferredLanguage(request.preferredLanguage());
        }
        return toResponse(farmer);
    }

    private User findFarmer(String subject) {
        UUID publicId;
        try {
            publicId = UUID.fromString(subject);
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid access token");
        }
        return userRepository.findByPublicId(publicId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Farmer profile not found"));
    }

    private FarmerProfileResponse toResponse(User farmer) {
        return new FarmerProfileResponse(
                farmer.getPublicId(),
                farmer.getName(),
                farmer.getPhoneNumber(),
                farmer.getDistrict(),
                farmer.getPreferredLanguage());
    }
}

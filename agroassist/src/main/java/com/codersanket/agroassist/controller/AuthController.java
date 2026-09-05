package com.codersanket.agroassist.controller;

import com.codersanket.agroassist.dto.UserRegisterRequestDto;
import com.codersanket.agroassist.dto.UserRegisterResponseDto;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    @PostMapping("register")
    public ResponseEntity<UserRegisterResponseDto> register(@RequestBody UserRegisterRequestDto userRegisterRequestDto){
        UserRegisterResponseDto userRegisterResponseDto = new UserRegisterResponseDto();
        userRegisterResponseDto.setName(userRegisterRequestDto.getName());
        userRegisterResponseDto.setIsSuccess(true);
        return ResponseEntity.status(201).body(userRegisterResponseDto);
    }
}

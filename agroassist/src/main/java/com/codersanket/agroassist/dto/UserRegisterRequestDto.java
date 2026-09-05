package com.codersanket.agroassist.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@RequiredArgsConstructor
public class UserRegisterRequestDto {
    private String name;

    private String email;

    private String password;

    private String district;
}

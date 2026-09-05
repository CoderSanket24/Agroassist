package com.codersanket.agroassist.dto;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@RequiredArgsConstructor
public class UserRegisterResponseDto {
    private String name;
    private Boolean isSuccess;
}

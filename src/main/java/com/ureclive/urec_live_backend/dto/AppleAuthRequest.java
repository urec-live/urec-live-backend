package com.ureclive.urec_live_backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AppleAuthRequest(
        @NotBlank @Size(max = 8192) String idToken,
        @NotBlank @Size(max = 4096) String authorizationCode,
        @NotBlank @Size(max = 128) String nonce) {}

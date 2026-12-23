package com.ureclive.urec_live_backend.security;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

public class AppleSignInException extends ResponseStatusException {
    public AppleSignInException(HttpStatus status, String message) { super(status, message); }
}

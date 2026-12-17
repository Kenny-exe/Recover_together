package com.recovertogether.backend.dto;

import java.time.LocalDateTime;

/**
 * Single-use partner invite code that lets two people pair without sharing
 * personal email addresses.
 */
public class PartnerInviteResponse {

    private String code;
    private LocalDateTime expiresAt;

    public PartnerInviteResponse() {
    }

    public PartnerInviteResponse(String code, LocalDateTime expiresAt) {
        this.code = code;
        this.expiresAt = expiresAt;
    }

    public String getCode() {
        return code;
    }

    public LocalDateTime getExpiresAt() {
        return expiresAt;
    }
}

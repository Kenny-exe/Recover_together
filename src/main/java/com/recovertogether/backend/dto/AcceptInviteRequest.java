package com.recovertogether.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class AcceptInviteRequest {

    @NotBlank(message = "Invite code is required")
    @Size(max = 16, message = "Invite code must be at most 16 characters")
    private String code;

    public AcceptInviteRequest() {
    }

    public AcceptInviteRequest(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }
}

package com.recovertogether.backend.dto;

import jakarta.validation.constraints.Size;

public class LogoutRequest {

    private String refreshToken;

    /** Optional FCM device token to deactivate on this device during logout. */
    @Size(max = 4096, message = "Device token must be at most 4096 characters")
    private String deviceToken;

    public LogoutRequest() {
    }

    public LogoutRequest(String refreshToken) {
        this(refreshToken, null);
    }

    public LogoutRequest(String refreshToken, String deviceToken) {
        this.refreshToken = refreshToken;
        this.deviceToken = deviceToken;
    }

    public String getRefreshToken() {
        return refreshToken;
    }

    public void setRefreshToken(String refreshToken) {
        this.refreshToken = refreshToken;
    }

    public String getDeviceToken() {
        return deviceToken;
    }

    public void setDeviceToken(String deviceToken) {
        this.deviceToken = deviceToken;
    }
}

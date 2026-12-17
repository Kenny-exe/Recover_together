package com.recovertogether.backend.dto;

import com.recovertogether.backend.entity.SupportRequest;

import java.time.LocalDateTime;

/**
 * Support request item visible inside the authenticated app so partners can
 * read the requester's note and acknowledge receipt.
 */
public class SupportRequestItemResponse {

    private Long id;
    private Long requesterId;
    private String requesterName;
    private String note;
    private boolean acknowledged;
    private LocalDateTime acknowledgedAt;
    private LocalDateTime createdAt;

    public SupportRequestItemResponse() {
    }

    public SupportRequestItemResponse(SupportRequest request) {
        this.id = request.getId();
        this.requesterId = request.getUser() == null ? null : request.getUser().getId();
        this.requesterName = request.getUser() == null ? null : request.getUser().getName();
        this.note = request.getNote();
        this.acknowledged = request.isAcknowledged();
        this.acknowledgedAt = request.getAcknowledgedAt();
        this.createdAt = request.getCreatedAt();
    }

    public Long getId() {
        return id;
    }

    public Long getRequesterId() {
        return requesterId;
    }

    public String getRequesterName() {
        return requesterName;
    }

    public String getNote() {
        return note;
    }

    public boolean isAcknowledged() {
        return acknowledged;
    }

    public LocalDateTime getAcknowledgedAt() {
        return acknowledgedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}

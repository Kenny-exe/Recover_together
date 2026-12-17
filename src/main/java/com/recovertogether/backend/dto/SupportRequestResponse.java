package com.recovertogether.backend.dto;

import java.util.Collections;
import java.util.List;

public class SupportRequestResponse {

    private Long requestId;
    private boolean partnerNotified;
    private String message;
    private List<String> fallbackResources;
    private String goal;
    private List<String> copingStrategies;
    private List<String> personalContacts;

    public SupportRequestResponse() {
    }

    public SupportRequestResponse(boolean partnerNotified, String message, List<String> fallbackResources) {
        this(null, partnerNotified, message, fallbackResources, null, Collections.emptyList(), Collections.emptyList());
    }

    public SupportRequestResponse(
            Long requestId,
            boolean partnerNotified,
            String message,
            List<String> fallbackResources,
            String goal,
            List<String> copingStrategies,
            List<String> personalContacts) {
        this.requestId = requestId;
        this.partnerNotified = partnerNotified;
        this.message = message;
        this.fallbackResources = fallbackResources != null ? fallbackResources : Collections.emptyList();
        this.goal = goal;
        this.copingStrategies = copingStrategies != null ? copingStrategies : Collections.emptyList();
        this.personalContacts = personalContacts != null ? personalContacts : Collections.emptyList();
    }

    public Long getRequestId() {
        return requestId;
    }

    public void setRequestId(Long requestId) {
        this.requestId = requestId;
    }

    public boolean isPartnerNotified() {
        return partnerNotified;
    }

    public void setPartnerNotified(boolean partnerNotified) {
        this.partnerNotified = partnerNotified;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public List<String> getFallbackResources() {
        return fallbackResources;
    }

    public void setFallbackResources(List<String> fallbackResources) {
        this.fallbackResources = fallbackResources;
    }

    public String getGoal() {
        return goal;
    }

    public void setGoal(String goal) {
        this.goal = goal;
    }

    public List<String> getCopingStrategies() {
        return copingStrategies;
    }

    public void setCopingStrategies(List<String> copingStrategies) {
        this.copingStrategies = copingStrategies;
    }

    public List<String> getPersonalContacts() {
        return personalContacts;
    }

    public void setPersonalContacts(List<String> personalContacts) {
        this.personalContacts = personalContacts;
    }
}

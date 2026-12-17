package com.recovertogether.backend.dto;

import java.util.Collections;
import java.util.List;

/**
 * Response returned when triggering an SOS alert. Works for both paired and
 * unpaired users, surfacing the caller's own recovery plan and crisis fallback
 * hotlines alongside partner notification status.
 */
public class SosResponse {

    private String message;
    private boolean partnerNotified;
    private String goal;
    private List<String> copingStrategies;
    private List<String> personalContacts;
    private List<String> fallbackResources;

    public SosResponse() {
    }

    public SosResponse(
            String message,
            boolean partnerNotified,
            String goal,
            List<String> copingStrategies,
            List<String> personalContacts,
            List<String> fallbackResources) {
        this.message = message;
        this.partnerNotified = partnerNotified;
        this.goal = goal;
        this.copingStrategies = copingStrategies != null ? copingStrategies : Collections.emptyList();
        this.personalContacts = personalContacts != null ? personalContacts : Collections.emptyList();
        this.fallbackResources = fallbackResources != null ? fallbackResources : Collections.emptyList();
    }

    public String getMessage() {
        return message;
    }

    public boolean isPartnerNotified() {
        return partnerNotified;
    }

    public String getGoal() {
        return goal;
    }

    public List<String> getCopingStrategies() {
        return copingStrategies;
    }

    public List<String> getPersonalContacts() {
        return personalContacts;
    }

    public List<String> getFallbackResources() {
        return fallbackResources;
    }
}

package com.recovertogether.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.ArrayList;
import java.util.List;

public class RecoveryPlanRequest {

    @NotBlank(message = "Recovery goal is required")
    @Size(max = 500, message = "Recovery goal must be at most 500 characters")
    private String goal;

    @Size(max = 50, message = "Coping strategies list must contain at most 50 items")
    private List<@Size(max = 255, message = "Each coping strategy must be at most 255 characters") String> copingStrategies = new ArrayList<>();

    @Size(max = 50, message = "Triggers list must contain at most 50 items")
    private List<@Size(max = 255, message = "Each trigger must be at most 255 characters") String> triggers = new ArrayList<>();

    @Size(max = 50, message = "Contacts list must contain at most 50 items")
    private List<@Size(max = 255, message = "Each contact must be at most 255 characters") String> contacts = new ArrayList<>();

    public RecoveryPlanRequest() {
    }

    public RecoveryPlanRequest(String goal, List<String> copingStrategies, List<String> triggers, List<String> contacts) {
        this.goal = goal;
        this.copingStrategies = copingStrategies != null ? copingStrategies : new ArrayList<>();
        this.triggers = triggers != null ? triggers : new ArrayList<>();
        this.contacts = contacts != null ? contacts : new ArrayList<>();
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
        this.copingStrategies = copingStrategies != null ? copingStrategies : new ArrayList<>();
    }

    public List<String> getTriggers() {
        return triggers;
    }

    public void setTriggers(List<String> triggers) {
        this.triggers = triggers != null ? triggers : new ArrayList<>();
    }

    public List<String> getContacts() {
        return contacts;
    }

    public void setContacts(List<String> contacts) {
        this.contacts = contacts != null ? contacts : new ArrayList<>();
    }
}

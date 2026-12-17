package com.recovertogether.backend.dto;

import com.recovertogether.backend.enums.CheckInStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class CheckInRequest
{
    @NotNull(message = "Check-in status is required")
    private CheckInStatus status;

    @Size(max = 500, message = "Note must be at most 500 characters")
    private String note;

    public CheckInStatus getStatus(){return status;}

    public void setStatus(CheckInStatus status) {this.status = status;}

    public String getNote() {return note;}

    public void setNote(String note) {this.note = note;}
}

package com.recovertogether.backend.dto;

import com.recovertogether.backend.entity.User;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class UserResponse
{
    private Long id;
    private String name;
    private String email;
    private String timezone;
    private LocalDate sobrietyStartDate;
    private LocalDateTime createdAt;

    public UserResponse(User user)
    {
        this.id= user.getId();
        this.name= user.getName();
        this.email= user.getEmail();
        this.timezone=user.getTimezone();
        this.sobrietyStartDate=user.getSobrietyStartDate();
        this.createdAt=user.getCreatedAt();
    }

    public Long getId(){return id;}
    public String getName(){return name;}
    public String getEmail(){return email;}
    public String getTimezone(){return timezone;}
    public LocalDate getSobrietyStartDate(){return sobrietyStartDate;}
    public LocalDateTime getCreatedAt(){return createdAt;}
}

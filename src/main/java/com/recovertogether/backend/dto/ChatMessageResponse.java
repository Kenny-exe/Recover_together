package com.recovertogether.backend.dto;

import com.recovertogether.backend.entity.Message;

import java.time.LocalDateTime;

public class ChatMessageResponse
{
    private Long id;
    private Long senderId;
    private String senderName;
    private String content;
    private boolean sosAlert;
    private LocalDateTime createdAt;

    public ChatMessageResponse(Message message)
    {
        this.id = message.getId();
        this.senderId = message.getSender() == null ? null : message.getSender().getId();
        this.senderName = message.getSender() == null ? null : message.getSender().getName();
        this.content = message.getContent();
        this.sosAlert = message.isSosAlert();
        this.createdAt = message.getCreatedAt();
    }

    public Long getId()
    {
        return id;
    }

    public Long getSenderId()
    {
        return senderId;
    }

    public String getSenderName()
    {
        return senderName;
    }

    public String getContent()
    {
        return content;
    }

    public boolean isSosAlert()
    {
        return sosAlert;
    }

    public LocalDateTime getCreatedAt()
    {
        return createdAt;
    }
}
package com.recovertogether.backend.controller;

import com.recovertogether.backend.dto.SosResponse;
import com.recovertogether.backend.dto.SupportRequestDto;
import com.recovertogether.backend.dto.SupportRequestItemResponse;
import com.recovertogether.backend.dto.SupportRequestResponse;
import com.recovertogether.backend.service.SupportService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/support")
public class SupportController
{
    private final SupportService supportService;
    public SupportController(SupportService supportService)
    {
        this.supportService=supportService;
    }

    @PostMapping("/sos")
    public SosResponse sendSOS()
    {
        return supportService.sendSOS();
    }

    @PostMapping("/request")
    public SupportRequestResponse requestSupport(@Valid @RequestBody(required = false) SupportRequestDto request)
    {
        String note = (request != null) ? request.getNote() : null;
        return supportService.requestSupport(note);
    }

    @GetMapping("/requests/partner")
    public List<SupportRequestItemResponse> getPartnerSupportRequests(
            @RequestParam(defaultValue = "20") int limit)
    {
        return supportService.getPartnerSupportRequests(limit);
    }

    @GetMapping("/requests/mine")
    public List<SupportRequestItemResponse> getMySupportRequests(
            @RequestParam(defaultValue = "20") int limit)
    {
        return supportService.getMySupportRequests(limit);
    }

    @PostMapping("/requests/{requestId}/acknowledge")
    public SupportRequestItemResponse acknowledgeSupportRequest(@PathVariable Long requestId)
    {
        return supportService.acknowledgeSupportRequest(requestId);
    }
}

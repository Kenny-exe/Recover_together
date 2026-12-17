package com.recovertogether.backend.dto;

import java.time.LocalDate;

public class PartnerStatusResponse
{
    private boolean partnerCheckedInToday;
    private Long daysSinceLastCheckIn;
    private LocalDate lastCheckInDate;

    public PartnerStatusResponse(
            boolean partnerCheckedInToday,
            Long daysSinceLastCheckIn,
            LocalDate lastCheckInDate)
    {
        this.partnerCheckedInToday = partnerCheckedInToday;
        this.daysSinceLastCheckIn = daysSinceLastCheckIn;
        this.lastCheckInDate = lastCheckInDate;
    }

    public boolean isPartnerCheckedInToday()
    {
        return partnerCheckedInToday;
    }

    public Long getDaysSinceLastCheckIn()
    {
        return daysSinceLastCheckIn;
    }

    public LocalDate getLastCheckInDate()
    {
        return lastCheckInDate;
    }
}

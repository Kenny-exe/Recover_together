package com.recovertogether.backend.dto;

import com.recovertogether.backend.enums.CheckInStatus;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

public class WeeklyReportResponse
{
    private long totalCheckIns;
    private long successDays;
    private long relapseDays;
    private long strugglingDays;
    private long strongUrgeDays;
    private long needSupportDays;
    private double successRate;
    private int currentStreak;
    private int bestStreak;
    private long cleanDays;
    private Map<CheckInStatus, Long> statusBreakdown;

    public WeeklyReportResponse(
            long successDays,
            long relapseDays,
            double successRate,
            int currentStreak,
            int bestStreak)
    {
        this(successDays + relapseDays, successDays, relapseDays, 0L, 0L, 0L,
                successRate, currentStreak, bestStreak, 0L, Collections.emptyMap());
    }

    public WeeklyReportResponse(
            long totalCheckIns,
            long successDays,
            long relapseDays,
            long strugglingDays,
            long strongUrgeDays,
            long needSupportDays,
            double successRate,
            int currentStreak,
            int bestStreak,
            long cleanDays,
            Map<CheckInStatus, Long> statusBreakdown)
    {
        this.totalCheckIns = totalCheckIns;
        this.successDays = successDays;
        this.relapseDays = relapseDays;
        this.strugglingDays = strugglingDays;
        this.strongUrgeDays = strongUrgeDays;
        this.needSupportDays = needSupportDays;
        this.successRate = successRate;
        this.currentStreak = currentStreak;
        this.bestStreak = bestStreak;
        this.cleanDays = cleanDays;
        this.statusBreakdown = statusBreakdown == null || statusBreakdown.isEmpty()
                ? Collections.emptyMap()
                : new EnumMap<>(statusBreakdown);
    }

    public long getTotalCheckIns() {return totalCheckIns;}

    public long getSuccessDays() {return successDays;}

    public long getRelapseDays() {return relapseDays;}

    public long getStrugglingDays() {return strugglingDays;}

    public long getStrongUrgeDays() {return strongUrgeDays;}

    public long getNeedSupportDays() {return needSupportDays;}

    public double getSuccessRate() {return successRate;}

    public int getCurrentStreak() {return currentStreak;}

    public int getBestStreak() {return bestStreak;}

    public long getCleanDays() {return cleanDays;}

    public Map<CheckInStatus, Long> getStatusBreakdown() {return statusBreakdown;}
}
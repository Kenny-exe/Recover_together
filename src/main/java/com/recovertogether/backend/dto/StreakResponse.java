package com.recovertogether.backend.dto;

public class StreakResponse
{
    private int currentStreak;
    private int bestStreak;
    private long cleanDays;

    public StreakResponse(int currentStreak, int bestStreak)
    {
        this(currentStreak, bestStreak, 0L);
    }

    public StreakResponse(int currentStreak, int bestStreak, long cleanDays)
    {
        this.currentStreak = currentStreak;
        this.bestStreak = bestStreak;
        this.cleanDays = cleanDays;
    }

    public int getCurrentStreak() {return currentStreak;}

    public int getBestStreak() {return bestStreak;}

    public long getCleanDays() {return cleanDays;}
}

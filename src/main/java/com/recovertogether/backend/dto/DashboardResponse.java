package com.recovertogether.backend.dto;

import java.time.LocalDateTime;

public class DashboardResponse
{
    private int currentStreak;
    private int bestStreak;
    private long cleanDays;
    private long totalCheckIns;
    private long successCount;
    private long relapseCount;
    private double successRate;
    private boolean checkedInToday;
    private long unreadMessages;
    private long unreadNotifications;
    private long pendingPartnerRequests;
    private Long partnerId;
    private String partnerName;
    private int partnerCurrentStreak;
    private int partnerBestStreak;
    private long partnerCleanDays;
    private LocalDateTime partnerLastSeen;
    private boolean partnerCheckedInToday;
    private long daysSinceLastCheckIn;
    private long achievementCount;

    public DashboardResponse(
            int currentStreak,
            int bestStreak,
            long totalCheckIns,
            long successCount,
            long relapseCount,
            double successRate,
            long unreadMessages,
            String partnerName,
            int partnerCurrentStreak,
            int partnerBestStreak,
            LocalDateTime partnerLastSeen,
            boolean partnerCheckedInToday,
            long daysSinceLastCheckIn,
            long achievementCount)
    {
        this(currentStreak, bestStreak, 0L, totalCheckIns, successCount, relapseCount, successRate,
                false, unreadMessages, 0L, 0L, null, partnerName, partnerCurrentStreak,
                partnerBestStreak, 0L, partnerLastSeen, partnerCheckedInToday, daysSinceLastCheckIn,
                achievementCount);
    }

    public DashboardResponse(
            int currentStreak,
            int bestStreak,
            long cleanDays,
            long totalCheckIns,
            long successCount,
            long relapseCount,
            double successRate,
            boolean checkedInToday,
            long unreadMessages,
            long unreadNotifications,
            long pendingPartnerRequests,
            Long partnerId,
            String partnerName,
            int partnerCurrentStreak,
            int partnerBestStreak,
            long partnerCleanDays,
            LocalDateTime partnerLastSeen,
            boolean partnerCheckedInToday,
            long daysSinceLastCheckIn,
            long achievementCount)
    {
        this.currentStreak = currentStreak;
        this.bestStreak = bestStreak;
        this.cleanDays = cleanDays;
        this.totalCheckIns = totalCheckIns;
        this.successCount = successCount;
        this.relapseCount = relapseCount;
        this.successRate = successRate;
        this.checkedInToday = checkedInToday;
        this.unreadMessages = unreadMessages;
        this.unreadNotifications = unreadNotifications;
        this.pendingPartnerRequests = pendingPartnerRequests;
        this.partnerId = partnerId;
        this.partnerName = partnerName;
        this.partnerCurrentStreak = partnerCurrentStreak;
        this.partnerBestStreak = partnerBestStreak;
        this.partnerCleanDays = partnerCleanDays;
        this.partnerLastSeen = partnerLastSeen;
        this.partnerCheckedInToday = partnerCheckedInToday;
        this.daysSinceLastCheckIn = daysSinceLastCheckIn;
        this.achievementCount = achievementCount;
    }

    public int getCurrentStreak(){ return currentStreak; }
    public int getBestStreak(){ return bestStreak; }
    public long getCleanDays(){ return cleanDays; }
    public long getTotalCheckIns(){ return totalCheckIns; }
    public long getSuccessCount(){ return successCount; }
    public long getRelapseCount(){ return relapseCount; }
    public double getSuccessRate(){ return successRate; }
    public boolean isCheckedInToday(){ return checkedInToday; }
    public long getUnreadMessages(){ return unreadMessages; }
    public long getUnreadNotifications(){ return unreadNotifications; }
    public long getPendingPartnerRequests(){ return pendingPartnerRequests; }
    public Long getPartnerId(){ return partnerId; }
    public String getPartnerName(){ return partnerName; }
    public int getPartnerCurrentStreak(){ return partnerCurrentStreak; }
    public int getPartnerBestStreak(){ return partnerBestStreak; }
    public long getPartnerCleanDays(){ return partnerCleanDays; }
    public LocalDateTime getPartnerLastSeen() {return partnerLastSeen;}
    public boolean isPartnerCheckedInToday() {return partnerCheckedInToday;}
    public long getDaysSinceLastCheckIn() {return daysSinceLastCheckIn;}
    public long getAchievementCount() {return achievementCount;}
    public void setAchievementCount(long achievementCount) {this.achievementCount = achievementCount;}
}
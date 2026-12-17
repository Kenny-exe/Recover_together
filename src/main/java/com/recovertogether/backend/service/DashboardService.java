package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.*;
import com.recovertogether.backend.entity.DailyCheckIn;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import com.recovertogether.backend.repository.AchievementRepository;
import com.recovertogether.backend.repository.DailyCheckInRepository;
import com.recovertogether.backend.repository.NotificationRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

@Service
public class DashboardService
{
    private final DailyCheckInService dailyCheckInService;
    private final PartnerRequestService partnerRequestService;
    private final MessageService messageService;
    private final DailyCheckInRepository dailyCheckInRepository;
    private final AchievementRepository achievementRepository;
    private final NotificationRepository notificationRepository;
    private final PartnerRequestRepository partnerRequestRepository;

    @Autowired
    public DashboardService(
            DailyCheckInService dailyCheckInService,
            PartnerRequestService partnerRequestService,
            MessageService messageService,
            DailyCheckInRepository dailyCheckInRepository,
            AchievementRepository achievementRepository,
            NotificationRepository notificationRepository,
            PartnerRequestRepository partnerRequestRepository)
    {
        this.dailyCheckInService = dailyCheckInService;
        this.partnerRequestService = partnerRequestService;
        this.messageService = messageService;
        this.dailyCheckInRepository = dailyCheckInRepository;
        this.achievementRepository = achievementRepository;
        this.notificationRepository = notificationRepository;
        this.partnerRequestRepository = partnerRequestRepository;
    }

    public DashboardService(
            DailyCheckInService dailyCheckInService,
            PartnerRequestService partnerRequestService,
            MessageService messageService,
            DailyCheckInRepository dailyCheckInRepository,
            AchievementRepository achievementRepository)
    {
        this(dailyCheckInService, partnerRequestService, messageService,
                dailyCheckInRepository, achievementRepository, null, null);
    }

    public DashboardResponse getDashboard()
    {
        User currentUser =
                (User) SecurityContextHolder
                        .getContext()
                        .getAuthentication()
                        .getPrincipal();

        CheckInStatsResponse stats =
                dailyCheckInService.getStats();

        boolean checkedInToday = dailyCheckInRepository
                .findByUserAndDate(currentUser, UserTimeZone.today(currentUser))
                .isPresent();

        UnreadCountResponse unread =
                messageService.getUnreadCount();

        long unreadNotifications = notificationRepository == null
                ? 0L
                : notificationRepository.countByReceiverAndReadFalse(currentUser);

        long pendingPartnerRequests = partnerRequestRepository == null
                ? 0L
                : partnerRequestRepository.countByReceiverAndStatus(currentUser, PartnerRequestStatus.PENDING);

        long achievementCount =
                achievementRepository.countByUser(currentUser);

        Optional<User> partnerOpt =
                partnerRequestService.findPartnerUser(currentUser);

        Long partnerId = null;
        String partnerName = null;
        int partnerCurrentStreak = 0;
        int partnerBestStreak = 0;
        long partnerCleanDays = 0;
        LocalDateTime partnerLastSeen = null;
        boolean partnerCheckedInToday = false;
        long daysSinceLastCheckIn = -1;

        if (partnerOpt.isPresent())
        {
            User partner = partnerOpt.get();
            partnerId = partner.getId();
            partnerName = partner.getName();
            partnerLastSeen = partner.getLastSeen();

            StreakResponse partnerStreak =
                    dailyCheckInService.calculateStreak(partner);
            partnerCurrentStreak = partnerStreak.getCurrentStreak();
            partnerBestStreak = partnerStreak.getBestStreak();
            partnerCleanDays = partnerStreak.getCleanDays();

            Optional<DailyCheckIn> latestCheckIn =
                    dailyCheckInRepository.findTopByUserOrderByDateDesc(partner);
            if (latestCheckIn.isPresent())
            {
                LocalDate lastDate = latestCheckIn.get().getDate();
                LocalDate partnerToday = UserTimeZone.today(partner);
                partnerCheckedInToday = !lastDate.isBefore(partnerToday);
                daysSinceLastCheckIn = Math.max(0L, ChronoUnit.DAYS.between(lastDate, partnerToday));
            }
        }

        return new DashboardResponse(
                stats.getCurrentStreak(),
                stats.getBestStreak(),
                stats.getCleanDays(),

                stats.getTotalCheckIns(),
                stats.getSuccessCount(),
                stats.getRelapseCount(),
                stats.getSuccessRate(),

                checkedInToday,
                unread.getUnreadCount(),
                unreadNotifications,
                pendingPartnerRequests,

                partnerId,
                partnerName,
                partnerCurrentStreak,
                partnerBestStreak,
                partnerCleanDays,

                partnerLastSeen,
                partnerCheckedInToday,
                daysSinceLastCheckIn,
                achievementCount
        );
    }
}
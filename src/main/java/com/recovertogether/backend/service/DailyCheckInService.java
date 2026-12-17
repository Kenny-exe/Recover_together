package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.*;
import com.recovertogether.backend.entity.DailyCheckIn;
import com.recovertogether.backend.entity.PartnerRequest;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.CheckInStatus;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import com.recovertogether.backend.repository.DailyCheckInRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import com.recovertogether.backend.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import com.recovertogether.backend.enums.NotificationType;
import org.springframework.data.domain.PageRequest;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

@Service
public class DailyCheckInService
{
    private final DailyCheckInRepository dailyCheckInRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;
    private final PartnerRequestRepository partnerRequestRepository;
    private final AchievementService achievementService;

    public DailyCheckInService(DailyCheckInRepository dailyCheckInRepository,
                               UserRepository userRepository,
                               NotificationService notificationService,
                               PartnerRequestRepository partnerRequestRepository,
                               AchievementService achievementService)
    {
        this.dailyCheckInRepository=dailyCheckInRepository;
        this.userRepository=userRepository;
        this.notificationService=notificationService;
        this.partnerRequestRepository=partnerRequestRepository;
        this.achievementService=achievementService;
    }

    @Transactional
    public void submitCheckIn(CheckInRequest request)
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        LocalDate today = UserTimeZone.today(currentUser);

        if(dailyCheckInRepository.findByUserAndDate(currentUser, today).isPresent())
        {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "You have already checked in today"
            );
        }

        DailyCheckIn checkIn = new DailyCheckIn();

        checkIn.setUser(currentUser);
        checkIn.setDate(today);
        checkIn.setStatus(request.getStatus());
        checkIn.setNote(request.getNote());

        dailyCheckInRepository.save(checkIn);
        StreakResponse streak=calculateStreak(currentUser);
        achievementService.checkMilestones(currentUser, streak.getCurrentStreak());

        notifyPartnerIfNeeded(currentUser, request.getStatus(), null);
    }

    /**
     * Updates today's check-in on the caller's local calendar day (creating it
     * if they have not checked in yet). Partner alerts only fire when
     * transitioning into RELAPSE or NEED_SUPPORT so edits do not spam.
     */
    @Transactional
    public CheckInResponse updateTodayCheckIn(CheckInRequest request)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        LocalDate today = UserTimeZone.today(currentUser);

        DailyCheckIn existing = dailyCheckInRepository.findByUserAndDate(currentUser, today).orElse(null);
        CheckInStatus previousStatus = existing == null ? null : existing.getStatus();

        DailyCheckIn checkIn = existing != null ? existing : new DailyCheckIn();
        checkIn.setUser(currentUser);
        checkIn.setDate(today);
        checkIn.setStatus(request.getStatus());
        checkIn.setNote(request.getNote());

        DailyCheckIn saved = dailyCheckInRepository.save(checkIn);
        StreakResponse streak = calculateStreak(currentUser);
        achievementService.checkMilestones(currentUser, streak.getCurrentStreak());

        notifyPartnerIfNeeded(currentUser, request.getStatus(), previousStatus);

        return new CheckInResponse(saved != null ? saved : checkIn);
    }

    private void notifyPartnerIfNeeded(User currentUser, CheckInStatus newStatus, CheckInStatus previousStatus)
    {
        if (newStatus == CheckInStatus.RELAPSE && previousStatus != CheckInStatus.RELAPSE)
        {
            User partner = findActivePartner(currentUser);
            if (partner != null)
            {
                notificationService.createNotification(
                        partner,
                        NotificationType.PARTNER_RELAPSE,
                        currentUser.getName() + " reported a relapse today"
                );
            }
        }
        else if (newStatus == CheckInStatus.NEED_SUPPORT && previousStatus != CheckInStatus.NEED_SUPPORT)
        {
            User partner = findActivePartner(currentUser);
            if (partner != null)
            {
                notificationService.createNotification(
                        partner,
                        NotificationType.SUPPORT_REQUEST,
                        "Your partner may need some support right now."
                );
            }
        }
    }

    private User findActivePartner(User currentUser)
    {
        PartnerRequest partnerRequest = partnerRequestRepository
                .findFirstBySenderAndStatus(currentUser, PartnerRequestStatus.ACCEPTED)
                .orElseGet(() -> partnerRequestRepository
                        .findFirstByReceiverAndStatus(currentUser, PartnerRequestStatus.ACCEPTED)
                        .orElse(null));

        if (partnerRequest == null)
        {
            return null;
        }
        return partnerRequest.getSender().getId().equals(currentUser.getId())
                ? partnerRequest.getReceiver()
                : partnerRequest.getSender();
    }

    private static final int MAX_HISTORY_LIMIT = 365;

    public List<CheckInResponse> getHistory(int limit)
    {
        if (limit < 1)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be at least 1");
        }
        int effectiveLimit = Math.min(limit, MAX_HISTORY_LIMIT);
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return dailyCheckInRepository
                .findByUserOrderByDateDesc(currentUser, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(CheckInResponse::new)
                .toList();
    }

    public CheckInResponse getLatestCheckIn()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        DailyCheckIn checkIn= dailyCheckInRepository.findTopByUserOrderByDateDesc(currentUser).orElseThrow(()->
                new ResponseStatusException(HttpStatus.NOT_FOUND,"No check-ins found"));

        return new CheckInResponse(checkIn);
    }

    public StreakResponse calculateStreak(User user)
    {
        List<DailyCheckIn> checkIns =
                dailyCheckInRepository.findByUserOrderByDateAsc(user);

        long cleanDays = computeCleanDays(user, checkIns);

        if(checkIns.isEmpty())
        {
            return new StreakResponse(0, 0, cleanDays);
        }

        int currentRun = 0;
        int bestStreak = 0;
        LocalDate previousDate = null;

        for(DailyCheckIn checkIn : checkIns)
        {
            if(checkIn.getStatus() != CheckInStatus.RELAPSE)
            {
                if(previousDate == null)
                {
                    currentRun = 1;
                }
                else if(previousDate.plusDays(1).equals(checkIn.getDate()))
                {
                    currentRun++;
                }
                else
                {
                    currentRun = 1;
                }

                bestStreak = Math.max(bestStreak,currentRun);
                previousDate = checkIn.getDate();
            }
            else
            {
                currentRun = 0;
                previousDate = null;
            }
        }

        int currentStreak = 0;

        DailyCheckIn latestCheckIn = checkIns.get(checkIns.size() - 1);
        LocalDate today = UserTimeZone.today(user);
        LocalDate yesterday = today.minusDays(1);
        LocalDate latestDate = latestCheckIn.getDate();

        // Tolerate latestDate == today + 1 when a user shifts timezone westward
        // after submitting today's check-in so an active streak is never reset.
        if (latestCheckIn.getStatus() != CheckInStatus.RELAPSE
                && !latestDate.isBefore(yesterday)
                && !latestDate.isAfter(today.plusDays(1)))
        {
            for(int i = checkIns.size()-1; i >= 0; i--)
            {
                DailyCheckIn checkIn = checkIns.get(i);

                if(checkIn.getStatus() != CheckInStatus.RELAPSE)
                {
                    if(currentStreak == 0)
                    {
                        currentStreak = 1;
                    }
                    else
                    {
                        LocalDate currentDate =
                                checkIns.get(i+1).getDate();

                        if(checkIn.getDate().plusDays(1).equals(currentDate))
                        {
                            currentStreak++;
                        }
                        else
                        {
                            break;
                        }
                    }
                }
                else
                {
                    break;
                }
            }
        }

        return new StreakResponse(
                currentStreak,
                bestStreak,
                cleanDays
        );
    }

    /**
     * Computes clean-day time independently of app check-in streaks so missing
     * a daily tap does not erase recovery progress:
     * - If a relapse occurred on or after sobrietyStartDate (or no start date
     *   is set), counts days elapsed since the latest relapse (0 on relapse day).
     * - Else if sobrietyStartDate is set, counts days elapsed since that date.
     * - Else if check-ins exist with no relapse, counts inclusive days since
     *   the earliest check-in.
     */
    private long computeCleanDays(User user, List<DailyCheckIn> checkIns)
    {
        LocalDate today = UserTimeZone.today(user);
        LocalDate sobrietyStart = user == null ? null : user.getSobrietyStartDate();

        LocalDate lastRelapseDate = null;
        LocalDate earliestCheckInDate = null;
        for (DailyCheckIn checkIn : checkIns)
        {
            if (checkIn.getDate() == null)
            {
                continue;
            }
            if (earliestCheckInDate == null || checkIn.getDate().isBefore(earliestCheckInDate))
            {
                earliestCheckInDate = checkIn.getDate();
            }
            if (checkIn.getStatus() == CheckInStatus.RELAPSE
                    && (lastRelapseDate == null || checkIn.getDate().isAfter(lastRelapseDate)))
            {
                lastRelapseDate = checkIn.getDate();
            }
        }

        if (lastRelapseDate != null && (sobrietyStart == null || !sobrietyStart.isAfter(lastRelapseDate)))
        {
            return Math.max(0L, ChronoUnit.DAYS.between(lastRelapseDate, today));
        }

        if (sobrietyStart != null)
        {
            return Math.max(0L, ChronoUnit.DAYS.between(sobrietyStart, today));
        }

        if (earliestCheckInDate != null)
        {
            return Math.max(1L, ChronoUnit.DAYS.between(earliestCheckInDate, today) + 1);
        }

        return 0L;
    }


    public StreakResponse getStreak()
    {
        User currentUser =
                (User) SecurityContextHolder
                        .getContext()
                        .getAuthentication()
                        .getPrincipal();

        return calculateStreak(currentUser);
    }

    public CheckInStatsResponse getStats()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        long totalCheckIns=dailyCheckInRepository.countByUser(currentUser);
        long relapseCount=dailyCheckInRepository.countByUserAndStatus(currentUser,CheckInStatus.RELAPSE);
        long successCount=totalCheckIns - relapseCount;

        double successRate=0.0;

        if(totalCheckIns>0)
        {
            successRate=((double) successCount/totalCheckIns)*100;
        }

        StreakResponse streak = getStreak();

        return new CheckInStatsResponse(
                totalCheckIns,
                successCount,
                relapseCount,
                successRate,
                streak.getCurrentStreak(),
                streak.getBestStreak(),
                streak.getCleanDays());
    }

    public WeeklyReportResponse getWeeklyReport()
    {
        User currentUser =
                (User) SecurityContextHolder
                        .getContext()
                        .getAuthentication()
                        .getPrincipal();

        LocalDate weekAgo =
                UserTimeZone.today(currentUser).minusDays(7);

        List<DailyCheckIn> checkIns =
                dailyCheckInRepository
                        .findByUserAndDateAfterOrderByDateDesc(
                                currentUser,
                                weekAgo
                        );

        Map<CheckInStatus, Long> breakdown = new EnumMap<>(CheckInStatus.class);
        for (CheckInStatus status : CheckInStatus.values())
        {
            breakdown.put(status, 0L);
        }
        for (DailyCheckIn checkIn : checkIns)
        {
            if (checkIn.getStatus() != null)
            {
                breakdown.merge(checkIn.getStatus(), 1L, Long::sum);
            }
        }

        long relapseDays = breakdown.get(CheckInStatus.RELAPSE);
        long strugglingDays = breakdown.get(CheckInStatus.STRUGGLING);
        long strongUrgeDays = breakdown.get(CheckInStatus.STRONG_URGE);
        long needSupportDays = breakdown.get(CheckInStatus.NEED_SUPPORT);
        long successDays = checkIns.size() - relapseDays;

        double successRate = 0.0;

        if(!checkIns.isEmpty())
        {
            successRate =
                    ((double) successDays
                            / checkIns.size()) * 100;
        }

        StreakResponse streak =
                calculateStreak(currentUser);

        return new WeeklyReportResponse(
                checkIns.size(),
                successDays,
                relapseDays,
                strugglingDays,
                strongUrgeDays,
                needSupportDays,
                successRate,
                streak.getCurrentStreak(),
                streak.getBestStreak(),
                streak.getCleanDays(),
                breakdown
        );
    }
}

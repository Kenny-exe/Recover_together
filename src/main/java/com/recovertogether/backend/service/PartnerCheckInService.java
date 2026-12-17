package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.PartnerCheckInResponse;
import com.recovertogether.backend.entity.DailyCheckIn;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.repository.DailyCheckInRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import com.recovertogether.backend.dto.PartnerStatusResponse;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class PartnerCheckInService
{
    private final DailyCheckInRepository dailyCheckInRepository;
    private final PartnerRequestService partnerRequestService;

    public PartnerCheckInService(
            DailyCheckInRepository dailyCheckInRepository,
            PartnerRequestService partnerRequestService)
    {
        this.dailyCheckInRepository = dailyCheckInRepository;
        this.partnerRequestService = partnerRequestService;
    }

    public PartnerCheckInResponse getPartnerLatestCheckIn()
    {
        User partnerUser =
                partnerRequestService.getCurrentPartnerUser();

        DailyCheckIn checkIn =
                dailyCheckInRepository
                        .findTopByUserOrderByDateDesc(partnerUser)
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND,
                                        "Partner has no check-ins"
                                ));

        return new PartnerCheckInResponse(checkIn);
    }
    private static final int MAX_HISTORY_LIMIT = 365;

    public List<PartnerCheckInResponse> getPartnerHistory(int limit)
    {
        if (limit < 1)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be at least 1");
        }
        int effectiveLimit = Math.min(limit, MAX_HISTORY_LIMIT);

        User partnerUser =
                partnerRequestService.getCurrentPartnerUser();

        return dailyCheckInRepository
                .findByUserOrderByDateDesc(partnerUser, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(PartnerCheckInResponse::new)
                .toList();
    }

    public PartnerStatusResponse getPartnerStatus()
    {
        User partnerUser=partnerRequestService.getCurrentPartnerUser();

        java.util.Optional<DailyCheckIn> latestOpt =
                dailyCheckInRepository.findTopByUserOrderByDateDesc(partnerUser);
        if (latestOpt.isEmpty())
        {
            return new PartnerStatusResponse(false, null, null);
        }

        LocalDate lastDate = latestOpt.get().getDate();
        LocalDate today = UserTimeZone.today(partnerUser);
        boolean checkedInToday = !lastDate.isBefore(today);
        long daysSince = Math.max(0L, ChronoUnit.DAYS.between(lastDate, today));
        return new PartnerStatusResponse(checkedInToday, daysSince, lastDate);
    }
}

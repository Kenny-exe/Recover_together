package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.ChatMessageResponse;
import com.recovertogether.backend.dto.SosResponse;
import com.recovertogether.backend.dto.SupportRequestItemResponse;
import com.recovertogether.backend.dto.SupportRequestResponse;
import com.recovertogether.backend.entity.Message;
import com.recovertogether.backend.entity.RecoveryPlan;
import com.recovertogether.backend.entity.SupportRequest;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.AuditAction;
import com.recovertogether.backend.enums.NotificationType;
import com.recovertogether.backend.repository.MessageRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import com.recovertogether.backend.repository.RecoveryPlanRepository;
import com.recovertogether.backend.repository.SupportRequestRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class SupportService
{
    private static final int MAX_SUPPORT_REQUEST_PAGE_SIZE = 100;

    private final PartnerRequestRepository partnerRequestRepository;
    private final MessageRepository messageRepository;
    private final NotificationService notificationService;
    private final PartnerRequestService partnerRequestService;
    private final SupportRequestRepository supportRequestRepository;
    private final RecoveryResourceService recoveryResourceService;
    private final AuditLogService auditLogService;
    private final RecoveryPlanRepository recoveryPlanRepository;
    private final RealtimeEventService realtimeEventService;

    @Autowired
    public SupportService(PartnerRequestRepository partnerRequestRepository,
                          MessageRepository messageRepository,
                          NotificationService notificationService,
                          PartnerRequestService partnerRequestService,
                          SupportRequestRepository supportRequestRepository,
                          RecoveryResourceService recoveryResourceService,
                          AuditLogService auditLogService,
                          RecoveryPlanRepository recoveryPlanRepository,
                          RealtimeEventService realtimeEventService)
    {
        this.messageRepository = messageRepository;
        this.partnerRequestRepository = partnerRequestRepository;
        this.notificationService = notificationService;
        this.partnerRequestService = partnerRequestService;
        this.supportRequestRepository = supportRequestRepository;
        this.recoveryResourceService = recoveryResourceService;
        this.auditLogService = auditLogService;
        this.recoveryPlanRepository = recoveryPlanRepository;
        this.realtimeEventService = realtimeEventService;
    }

    public SupportService(PartnerRequestRepository partnerRequestRepository,
                          MessageRepository messageRepository,
                          NotificationService notificationService,
                          PartnerRequestService partnerRequestService,
                          SupportRequestRepository supportRequestRepository,
                          RecoveryResourceService recoveryResourceService,
                          AuditLogService auditLogService)
    {
        this(partnerRequestRepository, messageRepository, notificationService, partnerRequestService,
                supportRequestRepository, recoveryResourceService, auditLogService, null, null);
    }

    /**
     * Triggers an SOS alert. When paired, alerts the partner via chat + SSE +
     * quiet-hours-bypassing SOS push. When unpaired, still returns the caller's
     * personal recovery plan and crisis fallback hotlines instead of failing 404.
     */
    public SosResponse sendSOS()
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Optional<User> partnerOpt = partnerRequestService.findPartnerUser(currentUser);

        PlanSnapshot plan = loadPlanSnapshot(currentUser);
        List<String> fallbacks = safeFallbackResources();

        if (partnerOpt.isPresent())
        {
            User partner = partnerOpt.get();

            boolean recentSOS = messageRepository.existsBySenderAndSosAlertTrueAndCreatedAtAfter(
                    currentUser, LocalDateTime.now().minusMinutes(1));
            if (recentSOS)
            {
                throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Please wait before sending another SOS");
            }

            Message sosMessage = new Message();
            sosMessage.setSender(currentUser);
            sosMessage.setReceiver(partner);
            sosMessage.setContent("SOS ALERT! YOUR PARTNER NEEDS HELP RIGHT NOW");
            sosMessage.setSosAlert(true);
            Message savedSos = messageRepository.save(sosMessage);
            Message effectiveSos = savedSos != null ? savedSos : sosMessage;

            notificationService.createNotification(
                    partner,
                    NotificationType.SOS_ALERT,
                    currentUser.getName() + " NEEDS SUPPORT IMMEDIATELY",
                    partnerMetadata(currentUser, null)
            );

            if (realtimeEventService != null)
            {
                try
                {
                    realtimeEventService.publish(partner.getId(), "message", new ChatMessageResponse(effectiveSos));
                }
                catch (Exception ignored)
                {
                    // Live SSE delivery is best-effort; message & notification are already persisted.
                }
            }

            auditLogService.log(AuditAction.SOS_TRIGGERED, currentUser.getId(), currentUser.getEmail(), "Partner paired");

            return new SosResponse(
                    "SOS alert sent to your partner",
                    true,
                    plan.goal(),
                    plan.copingStrategies(),
                    plan.contacts(),
                    fallbacks
            );
        }

        auditLogService.log(AuditAction.SOS_TRIGGERED, currentUser.getId(), currentUser.getEmail(), "Unpaired");

        return new SosResponse(
                "No partner is currently paired. Please reach out to a trusted contact or one of the crisis resources below right now.",
                false,
                plan.goal(),
                plan.copingStrategies(),
                plan.contacts(),
                fallbacks
        );
    }

    public SupportRequestResponse requestSupport(String note)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        Optional<User> partnerOpt = partnerRequestService.findPartnerUser(currentUser);
        PlanSnapshot plan = loadPlanSnapshot(currentUser);

        SupportRequest supportRequest = new SupportRequest();
        supportRequest.setUser(currentUser);
        supportRequest.setNote(note);

        if (partnerOpt.isPresent())
        {
            User partner = partnerOpt.get();
            supportRequest.setPartner(partner);
            SupportRequest saved = supportRequestRepository.save(supportRequest);
            Long savedId = saved != null ? saved.getId() : supportRequest.getId();

            notificationService.createNotification(
                    partner,
                    NotificationType.SUPPORT_REQUEST,
                    "Your partner may need some support right now.",
                    partnerMetadata(currentUser, savedId)
            );

            auditLogService.log(AuditAction.SUPPORT_REQUEST_CREATED, currentUser.getId(), currentUser.getEmail(), "Partner paired");

            return new SupportRequestResponse(
                    savedId,
                    true,
                    "Support request sent to your partner",
                    Collections.emptyList(),
                    plan.goal(),
                    plan.copingStrategies(),
                    plan.contacts()
            );
        }
        else
        {
            supportRequest.setPartner(null);
            SupportRequest saved = supportRequestRepository.save(supportRequest);
            Long savedId = saved != null ? saved.getId() : supportRequest.getId();

            List<String> fallbacks = safeFallbackResources();

            auditLogService.log(AuditAction.SUPPORT_REQUEST_CREATED, currentUser.getId(), currentUser.getEmail(), "Unpaired");

            return new SupportRequestResponse(
                    savedId,
                    false,
                    "No partner is currently paired. Reaching out for support is a courageous step; consider connecting with a trusted person or support group.",
                    fallbacks,
                    plan.goal(),
                    plan.copingStrategies(),
                    plan.contacts()
            );
        }
    }

    /**
     * Lists recent support requests sent by the caller's active partner so the
     * partner can read the note and acknowledge receipt inside the app.
     */
    public List<SupportRequestItemResponse> getPartnerSupportRequests(int limit)
    {
        int effectiveLimit = normalizeLimit(limit);
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        User partner = partnerRequestService.getPartner(currentUser);

        return supportRequestRepository
                .findByUserAndPartnerOrderByCreatedAtDesc(partner, currentUser, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(SupportRequestItemResponse::new)
                .toList();
    }

    /**
     * Lists the caller's own recent support requests and acknowledgement status.
     */
    public List<SupportRequestItemResponse> getMySupportRequests(int limit)
    {
        int effectiveLimit = normalizeLimit(limit);
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        return supportRequestRepository
                .findByUserOrderByCreatedAtDesc(currentUser, PageRequest.of(0, effectiveLimit))
                .stream()
                .map(SupportRequestItemResponse::new)
                .toList();
    }

    /**
     * Marks an incoming support request from the active partner as acknowledged
     * and notifies the requester that their partner saw it.
     */
    @Transactional
    public SupportRequestItemResponse acknowledgeSupportRequest(Long requestId)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        SupportRequest request = supportRequestRepository.findById(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Support request not found"));

        if (request.getPartner() == null || !request.getPartner().getId().equals(currentUser.getId()))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot acknowledge this support request");
        }

        Optional<User> activePartner = partnerRequestService.findPartnerUser(currentUser);
        if (activePartner.isEmpty() || !activePartner.get().getId().equals(request.getUser().getId()))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only acknowledge requests from your current partner");
        }

        if (!request.isAcknowledged())
        {
            request.setAcknowledged(true);
            request.setAcknowledgedAt(LocalDateTime.now());
            SupportRequest saved = supportRequestRepository.save(request);
            if (saved != null)
            {
                request = saved;
            }

            notificationService.createNotification(
                    request.getUser(),
                    NotificationType.SUPPORT_ACKNOWLEDGED,
                    currentUser.getName() + " saw your support request",
                    partnerMetadata(currentUser, request.getId())
            );
        }

        return new SupportRequestItemResponse(request);
    }

    private int normalizeLimit(int limit)
    {
        if (limit < 1)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Limit must be at least 1");
        }
        return Math.min(limit, MAX_SUPPORT_REQUEST_PAGE_SIZE);
    }

    private PlanSnapshot loadPlanSnapshot(User user)
    {
        if (recoveryPlanRepository == null)
        {
            return PlanSnapshot.EMPTY;
        }
        return recoveryPlanRepository.findByUser(user)
                .map(p -> new PlanSnapshot(
                        p.getGoal(),
                        p.getCopingStrategies() == null ? Collections.emptyList() : List.copyOf(p.getCopingStrategies()),
                        p.getContacts() == null ? Collections.emptyList() : List.copyOf(p.getContacts())
                ))
                .orElse(PlanSnapshot.EMPTY);
    }

    private List<String> safeFallbackResources()
    {
        List<String> fallbacks = recoveryResourceService.getFallbackResources(3);
        return fallbacks != null ? fallbacks : Collections.emptyList();
    }

    private Map<String, String> partnerMetadata(User actor, Long supportRequestId)
    {
        Map<String, String> data = new LinkedHashMap<>();
        if (actor != null && actor.getId() != null)
        {
            data.put("partnerId", actor.getId().toString());
        }
        if (actor != null && actor.getName() != null)
        {
            data.put("partnerName", actor.getName());
        }
        if (supportRequestId != null)
        {
            data.put("supportRequestId", supportRequestId.toString());
        }
        return data;
    }

    private record PlanSnapshot(String goal, List<String> copingStrategies, List<String> contacts)
    {
        static final PlanSnapshot EMPTY = new PlanSnapshot(null, Collections.emptyList(), Collections.emptyList());
    }
}

package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.*;
import com.recovertogether.backend.entity.PartnerInviteCode;
import com.recovertogether.backend.entity.PartnerRequest;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.AuditAction;
import com.recovertogether.backend.enums.NotificationType;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import com.recovertogether.backend.repository.MessageRepository;
import com.recovertogether.backend.repository.PartnerInviteCodeRepository;
import com.recovertogether.backend.repository.PartnerRequestRepository;
import com.recovertogether.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class PartnerRequestService
{
    private static final String INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int INVITE_CODE_LENGTH = 8;
    private static final Duration INVITE_TTL = Duration.ofHours(24);

    private final PartnerRequestRepository partnerRequestRepository;
    private final UserRepository userRepository;
    private final DailyCheckInService dailyCheckInService;
    private final AuditLogService auditLogService;
    private final MessageRepository messageRepository;
    private final NotificationService notificationService;
    private final PartnerInviteCodeRepository partnerInviteCodeRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public PartnerRequestService(
            PartnerRequestRepository partnerRequestRepository,
            UserRepository userRepository,
            DailyCheckInService dailyCheckInService,
            AuditLogService auditLogService,
            MessageRepository messageRepository,
            NotificationService notificationService,
            PartnerInviteCodeRepository partnerInviteCodeRepository)
    {
        this.partnerRequestRepository = partnerRequestRepository;
        this.userRepository = userRepository;
        this.dailyCheckInService = dailyCheckInService;
        this.auditLogService = auditLogService;
        this.messageRepository = messageRepository;
        this.notificationService = notificationService;
        this.partnerInviteCodeRepository = partnerInviteCodeRepository;
    }

    public PartnerRequestService(
            PartnerRequestRepository partnerRequestRepository,
            UserRepository userRepository,
            DailyCheckInService dailyCheckInService,
            AuditLogService auditLogService,
            MessageRepository messageRepository)
    {
        this(partnerRequestRepository, userRepository, dailyCheckInService, auditLogService,
                messageRepository, null, null);
    }

    public PartnerRequestService(
            PartnerRequestRepository partnerRequestRepository,
            UserRepository userRepository,
            DailyCheckInService dailyCheckInService,
            AuditLogService auditLogService)
    {
        this(partnerRequestRepository, userRepository, dailyCheckInService, auditLogService,
                null, null, null);
    }

    @Transactional
    public void sendRequest(Long receiverId)
    {
        User sender=(User) SecurityContextHolder.
                getContext().
                getAuthentication().
                getPrincipal();

        if(sender.getId().equals(receiverId))
        {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "You cannot send a request to yourself");
        }

        User receiver=userRepository.findById(receiverId).orElseThrow(()->
                new ResponseStatusException(HttpStatus.NOT_FOUND,"User not found"));

        if(hasActivePartner(sender))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You already have an active partner");
        }

        if(hasActivePartner(receiver))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User already has an active partner");
        }

        Optional<PartnerRequest> outgoing =
                partnerRequestRepository.findBySenderAndReceiver(sender, receiver);

        if(outgoing.isPresent())
        {
            PartnerRequest req = outgoing.get();
            if(req.getStatus() == PartnerRequestStatus.PENDING)
            {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request already exists");
            }
            if(req.getStatus() == PartnerRequestStatus.ACCEPTED)
            {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Users are already partners");
            }
            if(req.getStatus() == PartnerRequestStatus.REJECTED)
            {
                req.setStatus(PartnerRequestStatus.PENDING);
                partnerRequestRepository.save(req);
                notifyPartnerEvent(receiver, NotificationType.PARTNER_REQUEST_RECEIVED,
                        sender.getName() + " sent you a partner request");
                auditLogService.log(AuditAction.PARTNER_REQUEST_SENT, sender.getId(), sender.getEmail(), "Target User ID: " + receiverId);
                return;
            }
        }

        Optional<PartnerRequest> incoming =
                partnerRequestRepository.findBySenderAndReceiver(receiver, sender);

        if(incoming.isPresent())
        {
            PartnerRequest req = incoming.get();
            if(req.getStatus() == PartnerRequestStatus.PENDING)
            {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Request already exists");
            }
            if(req.getStatus() == PartnerRequestStatus.ACCEPTED)
            {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Users are already partners");
            }
            if(req.getStatus() == PartnerRequestStatus.REJECTED)
            {
                partnerRequestRepository.delete(req);
            }
        }

        PartnerRequest request = new PartnerRequest();
        request.setSender(sender);
        request.setReceiver(receiver);
        request.setStatus(PartnerRequestStatus.PENDING);
        partnerRequestRepository.save(request);
        notifyPartnerEvent(receiver, NotificationType.PARTNER_REQUEST_RECEIVED,
                sender.getName() + " sent you a partner request");
        auditLogService.log(AuditAction.PARTNER_REQUEST_SENT, sender.getId(), sender.getEmail(), "Target User ID: " + receiverId);
    }

    @Transactional
    public void cancelRequest(Long requestId)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        PartnerRequest request = partnerRequestRepository.findById(requestId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found"));

        if (!request.getSender().getId().equals(currentUser.getId()))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot cancel this request");
        }
        if (request.getStatus() != PartnerRequestStatus.PENDING)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only pending requests can be cancelled");
        }

        partnerRequestRepository.delete(request);
        auditLogService.log(AuditAction.PARTNER_REQUEST_CANCELLED, currentUser.getId(), currentUser.getEmail(), "Request ID: " + requestId);
    }

    @Transactional
    public void acceptRequest(Long requestId)
    {
        User currentUser=(User) SecurityContextHolder.
                getContext().
                getAuthentication().
                getPrincipal();

        PartnerRequest request=partnerRequestRepository.findById(requestId).orElseThrow(()
                ->new ResponseStatusException(HttpStatus.NOT_FOUND,"Request not found"));

        if(!request.getReceiver().getId().equals(currentUser.getId()))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot accept this request");
        }
        if(request.getStatus() != PartnerRequestStatus.PENDING)
        {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Request already processed");
        }

        lockUsersInOrder(request.getSender(), currentUser);

        if(hasActivePartner(currentUser))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You already have an active partner");
        }

        if(hasActivePartner(request.getSender()))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sender already has an active partner");
        }

        request.setStatus(PartnerRequestStatus.ACCEPTED);
        partnerRequestRepository.save(request);
        if (request.getId() != null)
        {
            partnerRequestRepository.rejectOtherPendingRequestsForPair(
                    request.getSender(),
                    request.getReceiver(),
                    request.getId(),
                    PartnerRequestStatus.PENDING,
                    PartnerRequestStatus.REJECTED
            );
        }
        invalidateInvitesForPair(request.getSender(), currentUser);
        notifyPartnerEvent(request.getSender(), NotificationType.PARTNER_REQUEST_ACCEPTED,
                currentUser.getName() + " accepted your partner request");
        auditLogService.log(AuditAction.PARTNER_REQUEST_ACCEPTED, currentUser.getId(), currentUser.getEmail(), "Request ID: " + requestId);
    }

    @Transactional
    public void rejectRequest(Long requestId)
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        PartnerRequest request=partnerRequestRepository.findById(requestId).orElseThrow(()->
                new ResponseStatusException(HttpStatus.NOT_FOUND,"Request not found"));

        if(!request.getReceiver().getId().equals(currentUser.getId()))
        {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"You cannot reject this request");
        }
        if(request.getStatus() != PartnerRequestStatus.PENDING)
        {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Request already processed"
            );
        }
        request.setStatus(PartnerRequestStatus.REJECTED);
        partnerRequestRepository.save(request);
        auditLogService.log(AuditAction.PARTNER_REQUEST_REJECTED, currentUser.getId(), currentUser.getEmail(), "Request ID: " + requestId);
    }

    /**
     * Creates a single-use, 24-hour invite code so the caller can pair with a
     * friend or accountability partner without sharing email addresses.
     */
    @Transactional
    public PartnerInviteResponse createInviteCode()
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        if (hasActivePartner(currentUser))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You already have an active partner");
        }

        partnerInviteCodeRepository.invalidateActiveForCreator(currentUser);

        String code = generateUniqueInviteCode();
        LocalDateTime expiresAt = LocalDateTime.now().plus(INVITE_TTL);
        PartnerInviteCode invite = new PartnerInviteCode(currentUser, code, expiresAt);
        partnerInviteCodeRepository.save(invite);

        auditLogService.log(AuditAction.PARTNER_INVITE_CREATED, currentUser.getId(), currentUser.getEmail(), null);
        return new PartnerInviteResponse(code, expiresAt);
    }

    /**
     * Atomically redeems a partner invite code, forming a 1-to-1 partnership
     * immediately without requiring email discovery.
     */
    @Transactional
    public PartnerResponse acceptInviteCode(String rawCode)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        String normalized = normalizeInviteCode(rawCode);
        if (normalized.isEmpty())
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite code");
        }

        PartnerInviteCode invite = partnerInviteCodeRepository.findByCode(normalized)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite code"));

        if (invite.isUsed() || invite.getExpiresAt().isBefore(LocalDateTime.now()))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite code");
        }

        User creator = invite.getCreator();
        if (creator.getId().equals(currentUser.getId()))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot accept your own invite code");
        }

        lockUsersInOrder(creator, currentUser);

        if (hasActivePartner(currentUser))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "You already have an active partner");
        }
        if (hasActivePartner(creator))
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "User already has an active partner");
        }

        if (partnerInviteCodeRepository.markUsedIfActive(invite.getId()) == 0)
        {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid or expired invite code");
        }

        // Reuse any pre-existing request row in either direction so the
        // (sender_id, receiver_id) unique constraint is always satisfied.
        Optional<PartnerRequest> existingForward = partnerRequestRepository.findBySenderAndReceiver(creator, currentUser);
        Optional<PartnerRequest> existingReverse = partnerRequestRepository.findBySenderAndReceiver(currentUser, creator);
        existingReverse.ifPresent(partnerRequestRepository::delete);

        PartnerRequest partnership = existingForward.orElseGet(PartnerRequest::new);
        partnership.setSender(creator);
        partnership.setReceiver(currentUser);
        partnership.setStatus(PartnerRequestStatus.ACCEPTED);
        PartnerRequest saved = partnerRequestRepository.save(partnership);
        PartnerRequest effective = saved != null ? saved : partnership;

        if (effective.getId() != null)
        {
            partnerRequestRepository.rejectOtherPendingRequestsForPair(
                    creator,
                    currentUser,
                    effective.getId(),
                    PartnerRequestStatus.PENDING,
                    PartnerRequestStatus.REJECTED
            );
        }
        invalidateInvitesForPair(creator, currentUser);

        notifyPartnerEvent(creator, NotificationType.PARTNER_REQUEST_ACCEPTED,
                currentUser.getName() + " connected with you using your invite code");
        auditLogService.log(AuditAction.PARTNER_REQUEST_ACCEPTED, currentUser.getId(), currentUser.getEmail(),
                "Via invite code from user ID: " + creator.getId());

        return new PartnerResponse(creator);
    }

    public List<PartnerRequestResponse> getIncomingRequests()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        return partnerRequestRepository.findByReceiverAndStatus(currentUser,
                PartnerRequestStatus.PENDING).
                stream().
                map(PartnerRequestResponse::new).
                toList();
    }

    public List<SentRequestResponse> getSentRequests()
    {
        User currentUser=
                (User) SecurityContextHolder
                        .getContext()
                        .getAuthentication()
                        .getPrincipal();

        return partnerRequestRepository
                .findBySenderAndStatus(
                        currentUser,
                        PartnerRequestStatus.PENDING
                )
                .stream()
                .map(SentRequestResponse::new)
                .toList();
    }

    public PartnerResponse getCurrentPartner()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        PartnerRequest request=partnerRequestRepository.findFirstBySenderAndStatus(currentUser,PartnerRequestStatus.ACCEPTED).
                orElseGet(()->
                        partnerRequestRepository.findFirstByReceiverAndStatus(currentUser,PartnerRequestStatus.ACCEPTED).
                                orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"No partner found")));
        User partner;

        if(request.getSender().getId().equals(currentUser.getId()))
        {
            partner=request.getReceiver();
        }
        else
        {
            partner=request.getSender();
        }
        return new PartnerResponse(partner);
    }

    public PartnerSummaryResponse getPartnerSummary()
    {
        PartnerResponse partner = getCurrentPartner();
        User partnerUser=userRepository.findByEmail(partner.getEmail()).orElseThrow();

        StreakResponse streak =
                dailyCheckInService.calculateStreak(partnerUser);

        return new PartnerSummaryResponse(
                partner.getName(),
                partner.getEmail(),
                streak.getCurrentStreak(),
                streak.getBestStreak()
        );
    }

    @Transactional
    public void unpair()
    {
        User currentUser =
                (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        PartnerRequest request =
                partnerRequestRepository.findFirstBySenderAndStatus(currentUser, PartnerRequestStatus.ACCEPTED)
                        .orElseGet(() -> partnerRequestRepository.findFirstByReceiverAndStatus(currentUser, PartnerRequestStatus.ACCEPTED)
                                        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No partner found"))
                        );

        User otherUser = null;
        if (request.getSender() != null && request.getReceiver() != null)
        {
            otherUser = request.getSender().getId().equals(currentUser.getId())
                    ? request.getReceiver()
                    : request.getSender();
        }

        if (messageRepository != null && request.getSender() != null && request.getReceiver() != null)
        {
            // Clear unread flags between the pair so neither user is left with
            // permanently unreadable unread-message badges after unpairing.
            messageRepository.markReceivedFromSenderAsRead(request.getSender(), request.getReceiver());
            messageRepository.markReceivedFromSenderAsRead(request.getReceiver(), request.getSender());
        }

        partnerRequestRepository.delete(request);
        if (otherUser != null)
        {
            notifyPartnerEvent(otherUser, NotificationType.PARTNER_UNPAIRED,
                    currentUser.getName() + " ended the partnership");
        }
        auditLogService.log(AuditAction.PARTNER_UNPAIRED, currentUser.getId(), currentUser.getEmail(), null);
    }

    public LastSeenResponse getPartnerLastSeen()
    {
        User partnerUser = getCurrentPartnerUser();

        return new LastSeenResponse(partnerUser.getName(), partnerUser.getLastSeen());
    }

    public Optional<User> findPartnerUser(User currentUser)
    {
        Optional<PartnerRequest> asSender =
                partnerRequestRepository.findFirstBySenderAndStatus(currentUser, PartnerRequestStatus.ACCEPTED);
        if (asSender.isPresent())
        {
            return Optional.ofNullable(asSender.get().getReceiver());
        }

        Optional<PartnerRequest> asReceiver =
                partnerRequestRepository.findFirstByReceiverAndStatus(currentUser, PartnerRequestStatus.ACCEPTED);
        if (asReceiver.isPresent())
        {
            return Optional.ofNullable(asReceiver.get().getSender());
        }

        return Optional.empty();
    }

    public User getCurrentPartnerUser()
    {
        User currentUser =
                (User) SecurityContextHolder
                        .getContext()
                        .getAuthentication()
                        .getPrincipal();

        return getPartner(currentUser);
    }

    public User getPartner(User currentUser)
    {
        return findPartnerUser(currentUser)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "No partner found"
                        )
                );
    }

    public boolean hasActivePartner(User user)
    {
        return partnerRequestRepository
                .findFirstBySenderAndStatus(user, PartnerRequestStatus.ACCEPTED)
                .isPresent()
            || partnerRequestRepository
                .findFirstByReceiverAndStatus(user, PartnerRequestStatus.ACCEPTED)
                .isPresent();
    }

    private void lockUsersInOrder(User userA, User userB)
    {
        Long idA = userA == null ? null : userA.getId();
        Long idB = userB == null ? null : userB.getId();
        if (idA != null && idB != null)
        {
            List<Long> lockOrder = idA < idB ? List.of(idA, idB) : List.of(idB, idA);
            userRepository.findAllByIdInOrderByIdAscForUpdate(lockOrder);
        }
    }

    private void invalidateInvitesForPair(User userA, User userB)
    {
        if (partnerInviteCodeRepository == null)
        {
            return;
        }
        if (userA != null)
        {
            partnerInviteCodeRepository.invalidateActiveForCreator(userA);
        }
        if (userB != null)
        {
            partnerInviteCodeRepository.invalidateActiveForCreator(userB);
        }
    }

    private void notifyPartnerEvent(User receiver, NotificationType type, String message)
    {
        if (notificationService != null && receiver != null)
        {
            notificationService.createNotification(receiver, type, message);
        }
    }

    private String normalizeInviteCode(String rawCode)
    {
        if (rawCode == null)
        {
            return "";
        }
        return rawCode.trim()
                .replace("-", "")
                .replace(" ", "")
                .toUpperCase(Locale.ROOT);
    }

    private String generateUniqueInviteCode()
    {
        for (int attempt = 0; attempt < 10; attempt++)
        {
            StringBuilder sb = new StringBuilder(INVITE_CODE_LENGTH);
            for (int i = 0; i < INVITE_CODE_LENGTH; i++)
            {
                sb.append(INVITE_ALPHABET.charAt(secureRandom.nextInt(INVITE_ALPHABET.length())));
            }
            String candidate = sb.toString();
            if (partnerInviteCodeRepository.findByCode(candidate).isEmpty())
            {
                return candidate;
            }
        }
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate invite code");
    }
}

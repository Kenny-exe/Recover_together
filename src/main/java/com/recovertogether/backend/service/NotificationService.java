package com.recovertogether.backend.service;

import com.recovertogether.backend.dto.NotificationResponse;
import com.recovertogether.backend.dto.UnreadCountResponse;
import com.recovertogether.backend.entity.Notification;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.NotificationType;
import com.recovertogether.backend.repository.NotificationRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@Service
public class NotificationService
{
    private final NotificationRepository notificationRepository;
    private final PushNotificationService pushNotificationService;
    private final RealtimeEventService realtimeEventService;
    private final NotificationPreferenceService notificationPreferenceService;
    private final AfterCommitDispatcher afterCommitDispatcher;

    @Autowired
    public NotificationService(NotificationRepository notificationRepository,
                               PushNotificationService pushNotificationService,
                               RealtimeEventService realtimeEventService,
                               NotificationPreferenceService notificationPreferenceService,
                               AfterCommitDispatcher afterCommitDispatcher)
    {
        this.notificationRepository = notificationRepository;
        this.pushNotificationService = pushNotificationService;
        this.realtimeEventService = realtimeEventService;
        this.notificationPreferenceService = notificationPreferenceService;
        this.afterCommitDispatcher = afterCommitDispatcher != null ? afterCommitDispatcher : AfterCommitDispatcher.direct();
    }

    public NotificationService(NotificationRepository notificationRepository,
                               PushNotificationService pushNotificationService,
                               RealtimeEventService realtimeEventService,
                               NotificationPreferenceService notificationPreferenceService)
    {
        this(notificationRepository, pushNotificationService, realtimeEventService,
                notificationPreferenceService, AfterCommitDispatcher.direct());
    }

    private static final int MAX_LIMIT = 100;

    /**
     * Returns a bounded newest-first page of notifications at the database
     * level, strictly ordered by monotonic ID DESC to match the exclusive
     * {@code beforeId} cursor without timestamp-tie drift.
     */
    public List<NotificationResponse> getNotifications(int limit, Long beforeId)
    {
        User currentUser = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (limit < 1)
        {limit = 1;}

        else if (limit > MAX_LIMIT)
        {limit = MAX_LIMIT;}

        PageRequest page = PageRequest.of(0, limit);
        List<Notification> notifications = beforeId != null
                ? notificationRepository.findByReceiverAndIdLessThanOrderByIdDesc(currentUser, beforeId, page)
                : notificationRepository.findByReceiverOrderByIdDesc(currentUser, page);

        return notifications.stream().map(NotificationResponse::new).toList();
    }

    public List<NotificationResponse> getNotifications(int limit)
    {
        return getNotifications(limit, null);
    }

    public UnreadCountResponse getUnreadCount()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        long count=notificationRepository.countByReceiverAndReadFalse(currentUser);
        return new UnreadCountResponse(count);
    }

    public void markAsRead(Long notificationId)
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        Notification notification=notificationRepository.findByIdAndReceiver(notificationId, currentUser).orElseThrow(()->
                new ResponseStatusException(HttpStatus.NOT_FOUND,"Notification not found"));

        if(!notification.isRead())
        {
            notification.setRead(true);
            notificationRepository.save(notification);
        }
    }

    public void createNotification(User receiver, NotificationType type, String message)
    {
        createNotification(receiver, type, message, java.util.Map.of());
    }

    public void createNotification(User receiver, NotificationType type, String message,
                                   java.util.Map<String, String> extraData)
    {
        Notification notification=new Notification();

        notification.setReceiver(receiver);
        notification.setType(type);
        notification.setMessage(message);
        Notification saved = notificationRepository.save(notification);
        Notification effective = saved != null ? saved : notification;

        java.util.Map<String, String> data = new java.util.HashMap<>();
        if (type != null)
        {
            data.put("type", type.name());
        }
        data.put("screen", screenFor(type));
        if (extraData != null)
        {
            data.putAll(extraData);
        }

        // Push honours the receiver's preferences and quiet hours (SOS always
        // bypasses them). Preference evaluation must never break the primary
        // workflow, so failures fall back to the previous "push anyway"
        // behaviour and the in-app notification is always kept.
        boolean pushAllowed = true;
        try
        {
            pushAllowed = notificationPreferenceService.shouldPush(receiver, type);
        }
        catch (Exception e)
        {
            // Preferences are advisory here; do not block notification creation.
        }

        final boolean shouldPush = pushAllowed;
        final boolean discreet = receiver != null && receiver.isDiscreetNotifications();
        final String pushTitle = discreet ? discreetTitleFor(type) : titleFor(type);
        final String pushBody = discreet ? discreetBodyFor(type) : message;
        final Long receiverId = receiver == null ? null : receiver.getId();
        final NotificationResponse ssePayload = new NotificationResponse(effective);

        // Defer external I/O (FCM HTTP + SSE) until AFTER the DB transaction
        // commits so rolled-back transactions never emit ghost alerts and DB
        // connections are released before network I/O begins.
        afterCommitDispatcher.runAfterCommit(() ->
        {
            if (shouldPush)
            {
                try
                {
                    pushNotificationService.push(receiver, pushTitle, pushBody, data);
                }
                catch (Exception e)
                {
                    // Push is best-effort.
                }
            }

            try
            {
                realtimeEventService.publish(receiverId, "notification", ssePayload);
            }
            catch (Exception e)
            {
                // Realtime delivery is best-effort as well.
            }
        });
    }

    /** Mobile screen route shipped in the push payload for tap navigation. */
    public static String screenFor(NotificationType type)
    {
        if (type == null)
        {
            return "home";
        }
        return switch (type)
        {
            case NEW_MESSAGE -> "chat";
            case SOS_ALERT -> "sos";
            case PARTNER_RELAPSE, PARTNER_REQUEST_RECEIVED, PARTNER_REQUEST_ACCEPTED, PARTNER_UNPAIRED -> "partner";
            case MISSED_CHECKIN -> "checkin";
            case ACHIEVEMENT_UNLOCKED, PARTNER_ACHIEVEMENT -> "achievements";
            case DAILY_CHECKIN_REMINDER -> "checkin";
            case SUPPORT_REQUEST, SUPPORT_ACKNOWLEDGED -> "support";
        };
    }

    public static String titleFor(NotificationType type)
    {
        if (type == null)
        {
            return "RecoverTogether";
        }
        return switch (type)
        {
            case NEW_MESSAGE -> "New message";
            case SOS_ALERT -> "SOS alert";
            case PARTNER_RELAPSE -> "Partner update";
            case MISSED_CHECKIN -> "Missed check-in";
            case ACHIEVEMENT_UNLOCKED -> "Achievement unlocked";
            case PARTNER_ACHIEVEMENT -> "Partner achievement";
            case DAILY_CHECKIN_REMINDER -> "Check-in reminder";
            case SUPPORT_REQUEST -> "Support request";
            case PARTNER_REQUEST_RECEIVED -> "Partner request";
            case PARTNER_REQUEST_ACCEPTED -> "Partner connected";
            case PARTNER_UNPAIRED -> "Partnership update";
            case SUPPORT_ACKNOWLEDGED -> "Support update";
        };
    }

    /** Generic lock-screen push title when discreet mode is enabled. */
    public static String discreetTitleFor(NotificationType type)
    {
        return type == NotificationType.SOS_ALERT ? "Urgent update" : "RecoverTogether";
    }

    /** Generic lock-screen push body when discreet mode is enabled. */
    public static String discreetBodyFor(NotificationType type)
    {
        return type == NotificationType.SOS_ALERT
                ? "Urgent update — open the app"
                : "You have a new update";
    }

    @Transactional
    public void deleteNotification(Long id)
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        long deleted=notificationRepository.deleteByIdAndReceiver(id,currentUser);

        if(deleted==0)
        {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Notification not found");
        }
    }

    @Transactional
    public void markAllAsRead()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        notificationRepository.markAllAsReadForReceiver(currentUser);
    }

    @Transactional
    public void deleteAllNotifications()
    {
        User currentUser=(User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();

        notificationRepository.deleteByReceiver(currentUser);
    }
}

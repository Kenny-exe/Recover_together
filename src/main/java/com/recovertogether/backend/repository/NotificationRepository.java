package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.Notification;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.NotificationType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface NotificationRepository extends JpaRepository<Notification, Long>
{
    List<Notification> findByReceiverOrderByCreatedAtDesc(User receiver);

    List<Notification> findByReceiverAndIdLessThanOrderByCreatedAtDesc(User receiver, Long beforeId);

    /** DB-level cursor pagination aligned strictly to monotonic ID DESC. */
    List<Notification> findByReceiverOrderByIdDesc(User receiver, Pageable pageable);

    List<Notification> findByReceiverAndIdLessThanOrderByIdDesc(User receiver, Long beforeId, Pageable pageable);

    long countByReceiverAndReadFalse(User receiver);
    Optional<Notification> findByIdAndReceiver(Long id, User receiver);
    boolean existsByReceiverAndTypeAndMessage(User receiver, NotificationType type, String message);
    boolean existsByReceiverAndTypeAndMessageAndCreatedAtAfter(
            User receiver, NotificationType type, String message, LocalDateTime createdAt);
    boolean existsByReceiverAndTypeAndCreatedAtAfter(
            User receiver, NotificationType type, LocalDateTime createdAt);
    long deleteByIdAndReceiver(Long id, User receiver);
    List<Notification> findByReceiverAndReadFalse(User receiver);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE Notification n SET n.read = true WHERE n.receiver = :receiver AND n.read = false")
    int markAllAsReadForReceiver(@Param("receiver") User receiver);

    long deleteByReceiver(User receiver);
}

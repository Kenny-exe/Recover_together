package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.CheckInReminderSchedule;
import com.recovertogether.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface CheckInReminderScheduleRepository extends JpaRepository<CheckInReminderSchedule, Long> {

    Optional<CheckInReminderSchedule> findByUserAndDate(User user, LocalDate date);

    boolean existsByUserAndDate(User user, LocalDate date);

    List<CheckInReminderSchedule> findByUserOrderByDateDesc(User user);

    /**
     * Atomically claims a due reminder schedule so overlapping scheduler ticks
     * or multiple replicas cannot dispatch the same reminder twice.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("UPDATE CheckInReminderSchedule s SET s.sent = true WHERE s.id = :id AND s.sent = false")
    int markSentIfUnsent(@Param("id") Long id);
}

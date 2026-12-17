package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.DailyCheckIn;
import com.recovertogether.backend.entity.User;
import com.recovertogether.backend.enums.CheckInStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface DailyCheckInRepository extends JpaRepository<DailyCheckIn,Long>
{
    List<DailyCheckIn> findByUser(User user);
    List<DailyCheckIn> findByUserOrderByDateDesc(User user);
    List<DailyCheckIn> findByUserOrderByDateDesc(User user, Pageable pageable);
    Optional<DailyCheckIn> findByUserAndDate(User user, LocalDate date);
    Optional<DailyCheckIn> findTopByUserOrderByDateDesc(User user);
    List<DailyCheckIn> findByUserOrderByDateAsc(User user);
    long countByUser(User user);
    long countByUserAndStatus(User user, CheckInStatus status);
    List<DailyCheckIn> findByUserAndDateAfterOrderByDateDesc(User user, LocalDate date);

}

package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long>
{
    boolean existsByEmail(String email);
    Optional<User> findByEmail(String email);

    /**
     * Targeted lastSeen update so request authentication never overwrites
     * concurrent profile, preference, or lockout changes via full-entity save().
     */
    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.lastSeen = :lastSeen WHERE u.id = :id")
    int updateLastSeen(@Param("id") Long id, @Param("lastSeen") LocalDateTime lastSeen);

    /**
     * Locks user rows in deterministic ID order to serialize cross-row
     * partnership state transitions without deadlocks.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id IN :ids ORDER BY u.id ASC")
    List<User> findAllByIdInOrderByIdAscForUpdate(@Param("ids") List<Long> ids);
}
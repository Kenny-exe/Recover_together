package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.PartnerInviteCode;
import com.recovertogether.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface PartnerInviteCodeRepository extends JpaRepository<PartnerInviteCode, Long> {

    Optional<PartnerInviteCode> findByCode(String code);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PartnerInviteCode c SET c.used = true WHERE c.creator = :creator AND c.used = false")
    int invalidateActiveForCreator(@Param("creator") User creator);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PartnerInviteCode c SET c.used = true WHERE c.id = :id AND c.used = false")
    int markUsedIfActive(@Param("id") Long id);
}

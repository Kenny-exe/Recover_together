package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.SupportRequest;
import com.recovertogether.backend.entity.User;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SupportRequestRepository extends JpaRepository<SupportRequest, Long> {
    List<SupportRequest> findByUserOrderByCreatedAtDesc(User user);
    List<SupportRequest> findByUserOrderByCreatedAtDesc(User user, Pageable pageable);
    List<SupportRequest> findByPartnerOrderByCreatedAtDesc(User partner);
    List<SupportRequest> findByUserAndPartnerOrderByCreatedAtDesc(User user, User partner, Pageable pageable);
}

package com.recovertogether.backend.repository;

import com.recovertogether.backend.entity.PartnerRequest;
import com.recovertogether.backend.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.recovertogether.backend.enums.PartnerRequestStatus;
import java.util.List;
import java.util.Optional;

public interface PartnerRequestRepository extends  JpaRepository<PartnerRequest, Long>
{
    List<PartnerRequest> findByReceiver(User receiver);
    List<PartnerRequest> findBySender(User sender);

    boolean existsBySenderAndReceiverAndStatus(
            User sender,
            User receiver,
            PartnerRequestStatus status);
    List<PartnerRequest> findByReceiverAndStatus(
            User receiver,
            PartnerRequestStatus status);
    long countByReceiverAndStatus(
            User receiver,
            PartnerRequestStatus status);
    List<PartnerRequest> findBySenderAndStatus(
            User sender,
            PartnerRequestStatus status);

    Optional<PartnerRequest> findFirstBySenderAndStatus(
            User sender,
            PartnerRequestStatus status);

    Optional<PartnerRequest> findFirstByReceiverAndStatus(
            User receiver,
            PartnerRequestStatus status);

    List<PartnerRequest> findByStatus(
            PartnerRequestStatus status
    );

    Optional<PartnerRequest> findBySenderAndReceiver(
            User sender,
            User receiver);

    /**
     * Closes out any other pending requests involving either newly paired user
     * so stale invitations cannot linger once a partnership is formed.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE PartnerRequest pr SET pr.status = :rejectedStatus "
            + "WHERE pr.status = :pendingStatus "
            + "AND pr.id <> :acceptedRequestId "
            + "AND (pr.sender IN (:userA, :userB) OR pr.receiver IN (:userA, :userB))")
    int rejectOtherPendingRequestsForPair(
            @Param("userA") User userA,
            @Param("userB") User userB,
            @Param("acceptedRequestId") Long acceptedRequestId,
            @Param("pendingStatus") PartnerRequestStatus pendingStatus,
            @Param("rejectedStatus") PartnerRequestStatus rejectedStatus);
}

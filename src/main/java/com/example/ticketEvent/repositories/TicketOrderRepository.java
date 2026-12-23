package com.example.ticketEvent.repositories;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.OrderStatus;
import com.example.ticketEvent.domain.entities.TicketOrder;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

@Repository
public interface TicketOrderRepository extends JpaRepository<TicketOrder, UUID> {

    boolean existsByEventId(UUID eventId);

    Page<TicketOrder> findByPurchaserIdOrderByCreatedAtDesc(UUID purchaserId, Pageable pageable);

    Optional<TicketOrder> findByIdAndPurchaserId(UUID id, UUID purchaserId);

    // Row lock on TicketOrder to serialize payment confirmation, order cancellation, and scheduled expiration
    @Query("SELECT o FROM TicketOrder o WHERE o.id = :id AND o.purchaser.id = :purchaserId")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<TicketOrder> findByIdAndPurchaserIdWithLock(
            @Param("id") UUID id,
            @Param("purchaserId") UUID purchaserId);

    @Query("SELECT o FROM TicketOrder o WHERE o.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<TicketOrder> findByIdWithLock(@Param("id") UUID id);

    // Returns only IDs of overdue PENDING orders in bounded batches so each order expires under its own short lock
    @Query("SELECT o.id FROM TicketOrder o WHERE o.status = :status AND o.holdExpiresAt <= :now ORDER BY o.holdExpiresAt ASC")
    List<UUID> findExpiredOrderIds(
            @Param("status") OrderStatus status,
            @Param("now") LocalDateTime now,
            Pageable pageable);
}

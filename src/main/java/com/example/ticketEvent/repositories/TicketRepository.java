package com.example.ticketEvent.repositories;

import java.time.LocalDateTime;
import java.util.Collection;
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

import com.example.ticketEvent.domain.entities.Ticket;
import com.example.ticketEvent.domain.entities.TicketEventStatus;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

@Repository
public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Integer countByTicketTypeId(UUID ticketTypeId);

    int countByTicketTypeIdAndStatusIn(UUID ticketTypeId, Collection<TicketEventStatus> statuses);

    int countByTicketTypeEventIdAndPurchaserIdAndStatusIn(
            UUID eventId,
            UUID purchaserId,
            Collection<TicketEventStatus> statuses);

    boolean existsByTicketTypeEventIdAndStatusIn(UUID eventId, Collection<TicketEventStatus> statuses);

    // Lazy-expiration aware inventory count: PURCHASED plus HELD whose hold window is still active
    @Query("""
            SELECT COUNT(t) FROM Ticket t
            WHERE t.ticketType.id = :ticketTypeId
              AND (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.PURCHASED
                   OR (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.HELD
                       AND t.holdExpiresAt > :now))
            """)
    int countActiveTicketsByTicketTypeId(@Param("ticketTypeId") UUID ticketTypeId, @Param("now") LocalDateTime now);

    // Lazy-expiration aware per-user per-event quota count (max 10 active tickets per event)
    @Query("""
            SELECT COUNT(t) FROM Ticket t
            WHERE t.ticketType.event.id = :eventId
              AND t.purchaser.id = :purchaserId
              AND (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.PURCHASED
                   OR (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.HELD
                       AND t.holdExpiresAt > :now))
            """)
    int countActiveTicketsByEventIdAndPurchaserId(
            @Param("eventId") UUID eventId,
            @Param("purchaserId") UUID purchaserId,
            @Param("now") LocalDateTime now);

    // Checks whether an event has any active (PURCHASED or unexpired HELD) tickets blocking edits/deletion
    @Query("""
            SELECT CASE WHEN COUNT(t) > 0 THEN true ELSE false END
            FROM Ticket t
            WHERE t.ticketType.event.id = :eventId
              AND (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.PURCHASED
                   OR (t.status = com.example.ticketEvent.domain.entities.TicketEventStatus.HELD
                       AND t.holdExpiresAt > :now))
            """)
    boolean existsActiveTicketsForEvent(@Param("eventId") UUID eventId, @Param("now") LocalDateTime now);

    // Row lock on Ticket to serialize concurrent check-ins and ticket cancellations
    @Query("SELECT t FROM Ticket t WHERE t.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<Ticket> findByIdWithLock(@Param("id") UUID id);

    // Lightweight scalar lookup avoids loading Ticket into the JPA L1 cache before acquiring row locks
    @Query("SELECT t.order.id FROM Ticket t WHERE t.id = :ticketId AND t.purchaser.id = :purchaserId")
    Optional<UUID> findOrderIdByIdAndPurchaserId(
            @Param("ticketId") UUID ticketId,
            @Param("purchaserId") UUID purchaserId);

    boolean existsByOrderIdAndStatusNot(UUID orderId, TicketEventStatus status);

    Page<Ticket> findByPurchaserId(UUID purchaserId, Pageable pageable);

    Optional<Ticket> findById(UUID ticketId);

    Optional<Ticket> findByIdAndPurchaserId(UUID ticketId, UUID purchaserId);

}

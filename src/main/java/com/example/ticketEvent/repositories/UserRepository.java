package com.example.ticketEvent.repositories;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.example.ticketEvent.domain.entities.User;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    // Lock #1 in purchase lock hierarchy: serializes concurrent purchases by the same user
    // so the per-user 10-ticket/event quota holds even across different ticket types
    @Query("SELECT u FROM User u WHERE u.id = :id")
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "5000"))
    Optional<User> findByIdWithLock(@Param("id") UUID id);
}

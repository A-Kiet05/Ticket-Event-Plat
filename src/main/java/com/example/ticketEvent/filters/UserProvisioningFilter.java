package com.example.ticketEvent.filters;

import java.io.IOException;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.example.ticketEvent.domain.entities.User;
import com.example.ticketEvent.repositories.UserRepository;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class UserProvisioningFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication != null && authentication.isAuthenticated() && authentication.getPrincipal() instanceof Jwt jwt) {
            provisionUserIfAbsent(jwt);
        }

        filterChain.doFilter(request, response);
    }

    private void provisionUserIfAbsent(Jwt jwt) {
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            log.warn("Authenticated JWT is missing subject claim; skipping user provisioning");
            return;
        }

        final UUID keycloakId;
        try {
            keycloakId = UUID.fromString(subject);
        } catch (IllegalArgumentException ex) {
            log.warn("Authenticated JWT has non-UUID subject claim: {}", subject);
            return;
        }

        if (userRepository.existsById(keycloakId)) {
            return;
        }

        String name = jwt.getClaimAsString("preferred_username");
        String email = jwt.getClaimAsString("email");

        User user = new User();
        user.setId(keycloakId);
        user.setName(name != null ? name : keycloakId.toString());
        user.setEmail(email != null ? email : "");

        try {
            userRepository.save(user);
        } catch (DataIntegrityViolationException ex) {
            // Concurrent first requests from the same Keycloak user may race past existsById
            log.debug("User {} was provisioned concurrently by another request", keycloakId);
        }
    }
}

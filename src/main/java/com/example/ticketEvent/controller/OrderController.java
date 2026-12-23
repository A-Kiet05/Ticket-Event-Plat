package com.example.ticketEvent.controller;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.ticketEvent.domain.dto.ConfirmPaymentRequestDTO;
import com.example.ticketEvent.domain.dto.ListOrderResponseDTO;
import com.example.ticketEvent.domain.dto.OrderResponseDTO;
import com.example.ticketEvent.domain.entities.TicketOrder;
import com.example.ticketEvent.exceptions.OrderNotFoundException;
import com.example.ticketEvent.mappers.OrderMapper;
import com.example.ticketEvent.service.OrderService;
import com.example.ticketEvent.ulti.JwtUtil;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping(path = "/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;
    private final OrderMapper orderMapper;

    @GetMapping
    public Page<ListOrderResponseDTO> listOrders(
            @AuthenticationPrincipal Jwt jwt,
            Pageable pageable) {
        return orderService.listOrdersForUser(JwtUtil.parseUserId(jwt), pageable)
                .map(orderMapper::toListOrderResponseDTO);
    }

    @GetMapping(path = "/{orderId}")
    public ResponseEntity<OrderResponseDTO> getOrder(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID orderId) {
        TicketOrder order = orderService.getOrderForUser(JwtUtil.parseUserId(jwt), orderId)
                .orElseThrow(() -> new OrderNotFoundException(
                        String.format("Order with ID '%s' was not found", orderId)));
        return ResponseEntity.ok(orderMapper.toOrderResponseDTO(order));
    }

    @PostMapping(path = "/{orderId}/pay")
    public ResponseEntity<OrderResponseDTO> confirmPayment(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID orderId,
            @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) ConfirmPaymentRequestDTO request) {
        boolean simulateSuccess = (request == null || request.getSimulateSuccess() == null)
                || Boolean.TRUE.equals(request.getSimulateSuccess());
        TicketOrder order = orderService.confirmPayment(
                JwtUtil.parseUserId(jwt),
                orderId,
                idempotencyKey,
                simulateSuccess);
        return ResponseEntity.ok(orderMapper.toOrderResponseDTO(order));
    }

    @PostMapping(path = "/{orderId}/cancel")
    public ResponseEntity<OrderResponseDTO> cancelPendingOrder(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID orderId) {
        TicketOrder order = orderService.cancelPendingOrder(JwtUtil.parseUserId(jwt), orderId);
        return ResponseEntity.ok(orderMapper.toOrderResponseDTO(order));
    }
}

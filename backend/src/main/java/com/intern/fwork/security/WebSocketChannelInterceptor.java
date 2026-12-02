package com.intern.fwork.security;

import com.intern.fwork.repositories.BoardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class WebSocketChannelInterceptor implements ChannelInterceptor {

    private static final String BOARD_TOPIC = "/topic/boards/";

    private final JwtService jwtService;
    private final CustomUserDetailsService userDetailsService;
    private final BoardRepository boardRepository;
    private final ConcurrentHashMap<String, UUID> sessionUsers = new ConcurrentHashMap<>();

    public ChannelInterceptor boardDelivery() {
        return new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                var headers = message.getHeaders();
                String destination = SimpMessageHeaderAccessor.getDestination(headers);
                if (SimpMessageHeaderAccessor.getMessageType(headers) != SimpMessageType.MESSAGE
                        || destination == null || !destination.startsWith(BOARD_TOPIC)) {
                    return message;
                }
                String sessionId = SimpMessageHeaderAccessor.getSessionId(headers);
                UUID userId = sessionId == null ? null : sessionUsers.get(sessionId);
                UUID boardId = parseBoardTopic(destination);
                return userId != null && boardId != null && boardRepository.isActiveBoardMember(boardId, userId)
                        ? message : null;
            }
        };
    }

    @EventListener
    public void removeSession(SessionDisconnectEvent event) {
        sessionUsers.remove(event.getSessionId());
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            throw new AccessDeniedException("Unsupported STOMP message");
        }

        StompCommand command = accessor.getCommand();
        if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
            authenticate(accessor);
        } else if (command == StompCommand.SUBSCRIBE) {
            authorizeSubscription(accessor);
        } else if (command != StompCommand.DISCONNECT && command != StompCommand.UNSUBSCRIBE
                && accessor.getMessageType() != SimpMessageType.HEARTBEAT) {
            // This application only publishes server-side events and has no client SEND destinations.
            throw new AccessDeniedException("Unsupported STOMP command");
        }
        return message;
    }

    private void authenticate(StompHeaderAccessor accessor) {
        String authHeader = accessor.getFirstNativeHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            throw new AccessDeniedException("STOMP authentication required");
        }

        String jwt = authHeader.substring(7);
        try {
            UserDetails details = userDetailsService.loadUserByUsername(jwtService.extractUsername(jwt));
            if (!(details instanceof CustomUserDetails principal) || accessor.getSessionId() == null
                    || !jwtService.isTokenValid(jwt, details)) {
                throw new AccessDeniedException("Invalid STOMP credentials");
            }
            if (sessionUsers.putIfAbsent(accessor.getSessionId(), principal.getUser().getId()) != null) {
                throw new AccessDeniedException("STOMP session already authenticated");
            }
            accessor.setUser(UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities()));
        } catch (RuntimeException ex) {
            throw new AccessDeniedException("Invalid STOMP credentials");
        }
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        if (!(accessor.getUser() instanceof UsernamePasswordAuthenticationToken auth)
                || !auth.isAuthenticated()
                || !(auth.getPrincipal() instanceof CustomUserDetails details)
                || destination == null || !destination.startsWith(BOARD_TOPIC)) {
            throw new AccessDeniedException("Board subscription denied");
        }

        UUID boardId = parseBoardTopic(destination);
        if (boardId == null || !boardRepository.isActiveBoardMember(boardId, details.getUser().getId())) {
            throw new AccessDeniedException("Board subscription denied");
        }
    }

    private UUID parseBoardTopic(String destination) {
        try {
            UUID boardId = UUID.fromString(destination.substring(BOARD_TOPIC.length()));
            return destination.equals(BOARD_TOPIC + boardId) ? boardId : null;
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}

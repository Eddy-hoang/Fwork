package com.intern.fwork.security;

import com.intern.fwork.entities.User;
import com.intern.fwork.enums.Role;
import com.intern.fwork.repositories.BoardRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebSocketChannelInterceptorTest {

    private final JwtService jwtService = mock(JwtService.class);
    private final CustomUserDetailsService users = mock(CustomUserDetailsService.class);
    private final BoardRepository boards = mock(BoardRepository.class);
    private final WebSocketChannelInterceptor interceptor = new WebSocketChannelInterceptor(jwtService, users, boards);

    @Test
    void boardSubscriptionRequiresAnActiveMembership() {
        UUID userId = UUID.randomUUID();
        UUID boardId = UUID.randomUUID();
        when(boards.isActiveBoardMember(boardId, userId)).thenReturn(true);
        CustomUserDetails principal = new CustomUserDetails(User.builder().id(userId).build());
        StompHeaderAccessor frame = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        frame.setUser(UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        frame.setDestination("/topic/boards/" + boardId);
        Message<byte[]> message = MessageBuilder.createMessage(new byte[0], frame.getMessageHeaders());

        assertSame(message, interceptor.preSend(message, null));
        when(boards.isActiveBoardMember(boardId, userId)).thenReturn(false);
        assertThrows(AccessDeniedException.class, () -> interceptor.preSend(message, null));
    }

    @Test
    void inboundCommandsAreDeniedUnlessSupported() {
        for (StompCommand command : List.of(StompCommand.SEND, StompCommand.SUBSCRIBE, StompCommand.CONNECT)) {
            StompHeaderAccessor frame = StompHeaderAccessor.create(command);
            Message<byte[]> message = MessageBuilder.createMessage(new byte[0], frame.getMessageHeaders());
            assertThrows(AccessDeniedException.class, () -> interceptor.preSend(message, null));
        }
        verifyNoInteractions(boards, users, jwtService);
    }

    @Test
    void existingSubscriptionStopsReceivingAfterMembershipRemoval() {
        UUID boardId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        var principal = new CustomUserDetails(User.builder().id(userId).role(Role.USER).build());
        when(jwtService.extractUsername("fixture")).thenReturn("fixture@example.invalid");
        when(users.loadUserByUsername("fixture@example.invalid")).thenReturn(principal);
        when(jwtService.isTokenValid("fixture", principal)).thenReturn(true);
        when(boards.isActiveBoardMember(boardId, userId)).thenReturn(true, false);

        var connect = StompHeaderAccessor.create(StompCommand.CONNECT);
        connect.setSessionId("session");
        connect.setNativeHeader("Authorization", "Bearer fixture");
        connect.setLeaveMutable(true);
        interceptor.preSend(MessageBuilder.createMessage(new byte[0], connect.getMessageHeaders()), null);

        var frame = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
        frame.setSessionId("session");
        frame.setDestination("/topic/boards/" + boardId);
        var message = MessageBuilder.createMessage(new byte[0], frame.getMessageHeaders());
        var outbound = interceptor.boardDelivery();
        assertSame(message, outbound.preSend(message, null));
        assertNull(outbound.preSend(message, null));
    }
}

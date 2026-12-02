package com.intern.fwork.controllers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.intern.fwork.dtos.request.SendInvitationRequest;
import com.intern.fwork.dtos.request.TransferOwnershipRequest;
import com.intern.fwork.dtos.request.UpdateMemberRoleRequest;
import com.intern.fwork.entities.*;
import com.intern.fwork.enums.InvitationStatus;
import com.intern.fwork.enums.Role;
import com.intern.fwork.enums.WorkspaceRole;
import com.intern.fwork.repositories.*;
import com.intern.fwork.security.CustomUserDetails;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
public class InvitationIntegrationTest {

    private MockMvc mockMvc;

    @Autowired
    private WebApplicationContext webApplicationContext;

    private final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());

    @Autowired private UserRepository userRepository;
    @Autowired private WorkspaceRepository workspaceRepository;
    @Autowired private WorkspaceMemberRepository workspaceMemberRepository;
    @Autowired private WorkspaceInvitationRepository invitationRepository;

    private User ownerUser;
    private User adminUser;
    private User memberUser;
    private Workspace workspace;
    private Authentication ownerAuth;
    private Authentication adminAuth;
    private Authentication memberAuth;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .apply(springSecurity())
                .build();

        ownerUser = userRepository.save(User.builder()
                .name("Owner")
                .email("owner_inv_" + UUID.randomUUID() + "@test.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .build());

        adminUser = userRepository.save(User.builder()
                .name("Admin")
                .email("admin_inv_" + UUID.randomUUID() + "@test.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .build());

        memberUser = userRepository.save(User.builder()
                .name("Member")
                .email("member_inv_" + UUID.randomUUID() + "@test.com")
                .passwordHash("hashed")
                .role(Role.USER)
                .build());

        workspace = workspaceRepository.save(Workspace.builder()
                .name("Invitation Test Workspace")
                .slug("inv-ws-" + UUID.randomUUID())
                .createdBy(ownerUser)
                .updatedBy(ownerUser)
                .build());

        workspaceMemberRepository.save(WorkspaceMember.builder()
                .workspace(workspace)
                .user(ownerUser)
                .role(WorkspaceRole.OWNER)
                .build());

        workspaceMemberRepository.save(WorkspaceMember.builder()
                .workspace(workspace)
                .user(adminUser)
                .role(WorkspaceRole.ADMIN)
                .build());

        workspaceMemberRepository.save(WorkspaceMember.builder()
                .workspace(workspace)
                .user(memberUser)
                .role(WorkspaceRole.MEMBER)
                .build());

        ownerAuth = new UsernamePasswordAuthenticationToken(new CustomUserDetails(ownerUser), null, new java.util.ArrayList<>());
        adminAuth = new UsernamePasswordAuthenticationToken(new CustomUserDetails(adminUser), null, new java.util.ArrayList<>());
        memberAuth = new UsernamePasswordAuthenticationToken(new CustomUserDetails(memberUser), null, new java.util.ArrayList<>());
    }

    @AfterEach
    void tearDown() {
        invitationRepository.deleteAll();
        workspaceMemberRepository.deleteAll();
        workspaceRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Send Invitation
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    void ownerCanSendInvitation() throws Exception {
        String email = "newuser_" + UUID.randomUUID() + "@test.com";
        SendInvitationRequest request = new SendInvitationRequest();
        request.setEmail(email);
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.email").value(email.toLowerCase()))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.role").value("MEMBER"));
    }

    @Test
    void adminCanSendInvitationForMemberRole() throws Exception {
        String email = "newuser_admin_" + UUID.randomUUID() + "@test.com";
        SendInvitationRequest request = new SendInvitationRequest();
        request.setEmail(email);
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(adminAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());
    }

    @Test
    void adminCannotSendInvitationForAdminRole() throws Exception {
        String email = "newadmin_" + UUID.randomUUID() + "@test.com";
        SendInvitationRequest request = new SendInvitationRequest();
        request.setEmail(email);
        request.setRole(WorkspaceRole.ADMIN);

        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(adminAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void memberCannotSendInvitation() throws Exception {
        SendInvitationRequest request = new SendInvitationRequest();
        request.setEmail("someone@test.com");
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(memberAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void duplicatePendingInvitationReturns409() throws Exception {
        String email = "dup_" + UUID.randomUUID() + "@test.com";
        SendInvitationRequest request = new SendInvitationRequest();
        request.setEmail(email);
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Second invite for same email
        mockMvc.perform(post("/api/workspaces/{id}/invitations", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Accept Invitation
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    void invitationAcceptanceChecksAccountAndLifecycle() throws Exception {
        User invitee = userRepository.save(User.builder().name("Invitee")
                .email(UUID.randomUUID() + "@example.invalid").passwordHash("test fixture")
                .role(Role.USER).build());
        var details = new CustomUserDetails(invitee);
        var inviteeAuth = UsernamePasswordAuthenticationToken.authenticated(details, null, details.getAuthorities());
        String token = UUID.randomUUID().toString();
        WorkspaceInvitation invitation = saveInvitation(invitee, token, java.time.LocalDateTime.now().plusDays(1));

        mockMvc.perform(post("/api/invitations/accept").param("token", token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/invitations/accept").param("token", token).with(authentication(ownerAuth)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/invitations/accept").param("token", UUID.randomUUID().toString())
                        .with(authentication(inviteeAuth)))
                .andExpect(status().isNotFound());

        String expired = UUID.randomUUID().toString();
        saveInvitation(invitee, expired, java.time.LocalDateTime.now().minusSeconds(1));
        mockMvc.perform(post("/api/invitations/accept").param("token", expired).with(authentication(inviteeAuth)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/invitations/accept").param("token", token).with(authentication(inviteeAuth)))
                .andExpect(status().isOk());
        assertThat(invitationRepository.findById(invitation.getId()).orElseThrow().getStatus())
                .isEqualTo(InvitationStatus.ACCEPTED);
        assertThat(workspaceMemberRepository.findByWorkspaceIdAndUserId(workspace.getId(), invitee.getId())).isPresent();
        mockMvc.perform(post("/api/invitations/accept").param("token", token).with(authentication(inviteeAuth)))
                .andExpect(status().isBadRequest());
    }

    private WorkspaceInvitation saveInvitation(User invitee, String token, java.time.LocalDateTime expiry) throws Exception {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256")
                .digest(token.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return invitationRepository.save(WorkspaceInvitation.builder().workspace(workspace)
                .email(invitee.getEmail()).invitedBy(ownerUser).role(WorkspaceRole.MEMBER)
                .tokenHash(java.util.HexFormat.of().formatHex(digest)).expiresAt(expiry).build());
    }

    @Test
    void ownerCanUpdateMemberRole() throws Exception {
        UpdateMemberRoleRequest request = new UpdateMemberRoleRequest();
        request.setUserId(memberUser.getId());
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(patch("/api/workspaces/{id}/members/role", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
    }

    @Test
    void ownerCanPromoteMemberToAdmin() throws Exception {
        UpdateMemberRoleRequest request = new UpdateMemberRoleRequest();
        request.setUserId(memberUser.getId());
        request.setRole(WorkspaceRole.ADMIN);

        mockMvc.perform(patch("/api/workspaces/{id}/members/role", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());

        WorkspaceMember updated = workspaceMemberRepository
                .findByWorkspaceIdAndUserId(workspace.getId(), memberUser.getId())
                .orElseThrow();
        assertThat(updated.getRole()).isEqualTo(WorkspaceRole.ADMIN);
    }

    @Test
    void cannotAssignOwnerRoleDirectly() throws Exception {
        UpdateMemberRoleRequest request = new UpdateMemberRoleRequest();
        request.setUserId(memberUser.getId());
        request.setRole(WorkspaceRole.OWNER);

        mockMvc.perform(patch("/api/workspaces/{id}/members/role", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void memberCannotUpdateRoles() throws Exception {
        UpdateMemberRoleRequest request = new UpdateMemberRoleRequest();
        request.setUserId(adminUser.getId());
        request.setRole(WorkspaceRole.MEMBER);

        mockMvc.perform(patch("/api/workspaces/{id}/members/role", workspace.getId())
                        .with(authentication(memberAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Transfer Ownership
    // ──────────────────────────────────────────────────────────────────────────

    @Test
    void ownerCanTransferOwnership() throws Exception {
        TransferOwnershipRequest request = new TransferOwnershipRequest();
        request.setNewOwnerId(adminUser.getId());

        mockMvc.perform(post("/api/workspaces/{id}/transfer-ownership", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // Verify roles in DB
        WorkspaceMember newOwnerMember = workspaceMemberRepository
                .findByWorkspaceIdAndUserId(workspace.getId(), adminUser.getId()).orElseThrow();
        WorkspaceMember oldOwnerMember = workspaceMemberRepository
                .findByWorkspaceIdAndUserId(workspace.getId(), ownerUser.getId()).orElseThrow();

        assertThat(newOwnerMember.getRole()).isEqualTo(WorkspaceRole.OWNER);
        assertThat(oldOwnerMember.getRole()).isEqualTo(WorkspaceRole.ADMIN);
    }

    @Test
    void adminCannotTransferOwnership() throws Exception {
        TransferOwnershipRequest request = new TransferOwnershipRequest();
        request.setNewOwnerId(memberUser.getId());

        mockMvc.perform(post("/api/workspaces/{id}/transfer-ownership", workspace.getId())
                        .with(authentication(adminAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    void cannotTransferOwnershipToSelf() throws Exception {
        TransferOwnershipRequest request = new TransferOwnershipRequest();
        request.setNewOwnerId(ownerUser.getId());

        mockMvc.perform(post("/api/workspaces/{id}/transfer-ownership", workspace.getId())
                        .with(authentication(ownerAuth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }
}

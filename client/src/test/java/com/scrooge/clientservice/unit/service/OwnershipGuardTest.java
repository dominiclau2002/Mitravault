package com.scrooge.clientservice.unit.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import com.scrooge.clientservice.service.OwnershipGuard;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

class OwnershipGuardTest {

    private final OwnershipGuard guard = new OwnershipGuard();

    @Test
    void actorWithNoAdminOrAgentRoleIsForbidden() {
        RequestActor actor = new RequestActor("unknown-sub", EnumSet.noneOf(UserRole.class));
        assertThrows(ForbiddenException.class, () -> guard.requireAdminOrOwner(actor, "agent-sub"));
    }

    @Test
    void adminIsForbiddenFromClientDomainAccess() {
        RequestActor actor = new RequestActor("admin-sub", EnumSet.of(UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> guard.requireAdminOrOwner(actor, "agent-sub"));
    }

    @Test
    void ownerAgentCanAccessOwnClient() {
        RequestActor actor = new RequestActor("agent-sub", EnumSet.of(UserRole.AGENT));
        assertDoesNotThrow(() -> guard.requireAdminOrOwner(actor, "agent-sub"));
    }

    @Test
    void nonOwnerAgentIsForbidden() {
        RequestActor actor = new RequestActor("agent-sub", EnumSet.of(UserRole.AGENT));
        assertThrows(ForbiddenException.class, () -> guard.requireAdminOrOwner(actor, "other-agent"));
    }

    @Test
    void resolveAgentIdForCreateReturnsSubjectForAgent() {
        RequestActor actor = new RequestActor("agent-sub", EnumSet.of(UserRole.AGENT));
        assertEquals("agent-sub", guard.resolveAgentIdForCreate(actor));
    }

    @Test
    void resolveAgentIdForCreateRejectsAdmin() {
        RequestActor actor = new RequestActor("admin-sub", EnumSet.of(UserRole.ADMIN));
        assertThrows(ForbiddenException.class, () -> guard.resolveAgentIdForCreate(actor));
    }

    @Test
    void resolveAgentIdForCreateRejectsActorWithoutRole() {
        RequestActor actor = new RequestActor("unknown-sub", EnumSet.noneOf(UserRole.class));
        assertThrows(ForbiddenException.class, () -> guard.resolveAgentIdForCreate(actor));
    }
}

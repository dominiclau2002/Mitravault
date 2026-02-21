package com.scrooge.clientservice.service;

import com.scrooge.clientservice.fault.ForbiddenException;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.UserRole;
import org.springframework.stereotype.Component;


// Centralized ownership enforcement component.
// Implements ADMIN override and AGENT ownership validation.
@Component
public class OwnershipGuard {

    /**
     * Ensures that the actor is either:
     * - ADMIN (full access), or
     * - AGENT who owns the target client.
     * Throws ForbiddenException if ownership rules are violated.
     */
    public void requireAdminOrOwner(RequestActor actor, String ownerAgentId) {
        if (actor.hasRole(UserRole.ADMIN)) {
            return;
        }
        if (actor.hasRole(UserRole.AGENT) && actor.subject().equals(ownerAgentId)) {
            return;
        }
        throw new ForbiddenException("Ownership violation");
    }

    /**
     * Resolves agent_id for client creation.
     * Only AGENT users may create clients.
     * agent_id is derived strictly from JWT subject
     * Throws ForbiddenException for unsupported roles.
     */
    public String resolveAgentIdForCreate(RequestActor actor) {
        if (actor.hasRole(UserRole.AGENT)) {
            return actor.subject();
        }
        throw new ForbiddenException("Role not permitted");
    }
}

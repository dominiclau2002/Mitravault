package com.example.account.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.exception.ForbiddenException;
import com.example.account.exception.NotFoundException;
import com.example.account.repository.AccountRepository;
import com.example.account.security.RequestActor;
import com.example.account.security.UserRole;

@Service
public class AccountService {

    private final AccountRepository accountRepository;
    private final LogPublisher logPublisher;

    @Autowired
    public AccountService(AccountRepository accountRepository, LogPublisher logPublisher) {
        this.accountRepository = accountRepository;
        this.logPublisher = logPublisher;
    }

    // ---------------------------------------------------------------------------
    // Authorization helper — mirrors client-service's requireAgent() pattern.
    // All account endpoints are AGENT-only; ADMIN has no access to account data.
    // Returns the agent's subject (user ID) for use in ownership checks.
    // ---------------------------------------------------------------------------
    private String requireAgent(RequestActor actor) {
        if (!actor.hasRole(UserRole.AGENT)) {
            throw new ForbiddenException("Only agents may perform this operation");
        }
        return actor.subject();
    }

    public AccountResponseDTO createAccount(AccountRequestDTO request, RequestActor actor) {
        String agentId = requireAgent(actor);
        AccountResponseDTO result = accountRepository.createAccount(
                request.getClientID(),
                request.getAccountType(),
                request.getAccountStatus(),
                request.getInitialDeposit(),
                request.getCurrency(),
                request.getBranchID(),
                agentId);
        logPublisher.publish(LogMessage.of("CREATE", result.getClientID(), agentId));
        return result;
    }

    // Returns only accounts this agent created for the given client.
    // Returns an empty list (not 404) when the client exists but the agent owns none —
    // this avoids leaking whether other agents have accounts for this client.
    public List<AccountResponseDTO> getAccountByClientID(String clientID, RequestActor actor) {
        String agentId = requireAgent(actor);
        return accountRepository.getAccountByClientIDAndAgentID(clientID, agentId);
    }

    // Returns all accounts this agent created across all clients.
    public List<AccountResponseDTO> getAllAccounts(RequestActor actor) {
        String agentId = requireAgent(actor);
        return accountRepository.getAccountsByAgentID(agentId);
    }

    // Ownership check: returns 404 (not 403) when the account exists but belongs to
    // a different agent — prevents leaking the existence of other agents' accounts.
    public AccountResponseDTO deleteAccount(String accountID, RequestActor actor) {
        String agentId = requireAgent(actor);
        AccountResponseDTO account = accountRepository.getAccountByAccountID(accountID);
        if (account.getAccountID() == null) {
            throw new NotFoundException("Account not found: " + accountID);
        }
        if (!agentId.equals(account.getAgentID())) {
            throw new NotFoundException("Account not found: " + accountID);
        }
        AccountResponseDTO deleted = accountRepository.deleteAccount(accountID);
        logPublisher.publish(LogMessage.of("DELETE", deleted.getClientID(), agentId));
        return deleted;
    }

    // GDPR cascade endpoint: requires AGENT role but deletes ALL accounts for the
    // client regardless of which agent created them, since the client-service has
    // already verified the calling agent owns the client record.
    public int deleteAllByClientID(String clientID, RequestActor actor) {
        requireAgent(actor);
        return accountRepository.deleteAllByClientID(clientID);
    }
}

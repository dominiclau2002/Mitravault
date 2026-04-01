package com.example.account.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.repository.AccountRepository;

@Service
public class AccountService {
    private AccountRepository accountRepository;
    private LogPublisher logPublisher;

    @Autowired
    public AccountService(AccountRepository accountRepository, LogPublisher logPublisher) {
        this.accountRepository = accountRepository;
        this.logPublisher = logPublisher;
    }

    public AccountResponseDTO createAccount(AccountRequestDTO request, String agentId) {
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

    public List<AccountResponseDTO> getAccountByClientID(String clientID) {
        return accountRepository.getAccountByClientID(clientID);
    }

    public List<AccountResponseDTO> getAllAccounts() {
        return accountRepository.getAllAccounts();
    }

    public AccountResponseDTO deleteAccount(String accountID, String agentId) {
        AccountResponseDTO deletedAccount = accountRepository.deleteAccount(accountID);
        logPublisher.publish(LogMessage.of("DELETE", deletedAccount.getClientID(), agentId));
        return deletedAccount;
    }

    public int deleteAllByClientID(String clientID) {
        return accountRepository.deleteAllByClientID(clientID);
    }
}

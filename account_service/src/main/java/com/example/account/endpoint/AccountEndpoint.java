package com.example.account.endpoint;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;
import org.springframework.ws.soap.security.wss4j2.Wss4jSecurityInterceptor;

import com.example.account.repository.AccountRepository;

import account.schema.CreateAccountRequest;
import account.schema.CreateAccountResponse;
import account.schema.GetAccountByClientIDRequest;
import account.schema.GetAccountsResponse;
import account.schema.DeleteAccountRequest;
import account.schema.DeleteAccountResponse;

@Endpoint
public class AccountEndpoint {
    
    private static final String NAMESPACE_URI = "http://account/schema";
    private AccountRepository accountRepository;

    @Autowired
    public AccountEndpoint(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "createAccountRequest")
    @ResponsePayload
    public CreateAccountResponse createAccount(@RequestPayload CreateAccountRequest request) {
        return accountRepository.createAccount(
            request.getClientID(), 
            request.getAccountType(), 
            request.getAccountStatus(),
            request.getInitialDeposit(),
            request.getCurrency(),
            request.getBranchID());
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "getAccountByClientIDRequest")
    @ResponsePayload
    public GetAccountsResponse getAccount(@RequestPayload GetAccountByClientIDRequest request) {
        return accountRepository.getAccountByClientID(request.getClientID());
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "getAllAccountsRequest")
    @ResponsePayload
    public GetAccountsResponse getAllAccounts() {
        return accountRepository.getAllAccounts();
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "deleteAccountRequest")
    @ResponsePayload
    public DeleteAccountResponse deleteAccount(@RequestPayload DeleteAccountRequest request) {
        return accountRepository.deleteAccount(request.getAccountID());
    }

}
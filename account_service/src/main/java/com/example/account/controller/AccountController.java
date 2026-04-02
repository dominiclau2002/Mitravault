package com.example.account.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

import com.example.account.service.AccountService;
import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private AccountService accountService;

    @Autowired
    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("")
    public ResponseEntity<AccountResponseDTO> createAccount(
            @RequestBody AccountRequestDTO request,
            JwtAuthenticationToken authentication) {
        String agentId = authentication != null ? authentication.getName() : "anonymous";
        return ResponseEntity.ok(accountService.createAccount(request, agentId));
    }

    @DeleteMapping("/{accountID}")
    public ResponseEntity<AccountResponseDTO> deleteAccount(
            @PathVariable String accountID,
            JwtAuthenticationToken authentication) {
        String agentId = authentication != null ? authentication.getName() : "anonymous";
        return ResponseEntity.ok(accountService.deleteAccount(accountID, agentId));
    }

    @GetMapping("/{clientID}")
    public ResponseEntity<List<AccountResponseDTO>> getAccountByClientID(@PathVariable String clientID) {
        return ResponseEntity.ok(accountService.getAccountByClientID(clientID));
    }

    @GetMapping("")
    public ResponseEntity<List<AccountResponseDTO>> getAllAccounts() {
        return ResponseEntity.ok(accountService.getAllAccounts());
    }

    @DeleteMapping("/client/{clientID}")
    public ResponseEntity<Map<String, Object>> deleteAccountsByClientID(@PathVariable String clientID) {
        int deleted = accountService.deleteAllByClientID(clientID);
        return ResponseEntity.ok(Map.of("deleted", deleted, "clientID", clientID));
    }
}

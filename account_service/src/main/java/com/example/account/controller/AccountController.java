package com.example.account.controller;

import java.util.List;
import java.util.Map;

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

import com.example.account.dto.AccountRequestDTO;
import com.example.account.dto.AccountResponseDTO;
import com.example.account.security.RequestActor;
import com.example.account.security.RequestActorResolver;
import com.example.account.service.AccountService;

@RestController
@RequestMapping("/api/v1/accounts")
public class AccountController {

    private final AccountService accountService;

    @Autowired
    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @PostMapping("")
    public ResponseEntity<AccountResponseDTO> createAccount(
            @RequestBody AccountRequestDTO request,
            JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(authentication.getToken());
        return ResponseEntity.ok(accountService.createAccount(request, actor));
    }

    @DeleteMapping("/{accountID}")
    public ResponseEntity<AccountResponseDTO> deleteAccount(
            @PathVariable String accountID,
            JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(authentication.getToken());
        return ResponseEntity.ok(accountService.deleteAccount(accountID, actor));
    }

    @GetMapping("/{clientID}")
    public ResponseEntity<List<AccountResponseDTO>> getAccountByClientID(
            @PathVariable String clientID,
            JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(authentication.getToken());
        return ResponseEntity.ok(accountService.getAccountByClientID(clientID, actor));
    }

    @GetMapping("")
    public ResponseEntity<List<AccountResponseDTO>> getAllAccounts(
            JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(authentication.getToken());
        return ResponseEntity.ok(accountService.getAllAccounts(actor));
    }

    @DeleteMapping("/client/{clientID}")
    public ResponseEntity<Map<String, Object>> deleteAccountsByClientID(
            @PathVariable String clientID,
            JwtAuthenticationToken authentication) {
        RequestActor actor = RequestActorResolver.fromJwt(authentication.getToken());
        int deleted = accountService.deleteAllByClientID(clientID, actor);
        return ResponseEntity.ok(Map.of("deleted", deleted, "clientID", clientID));
    }
}

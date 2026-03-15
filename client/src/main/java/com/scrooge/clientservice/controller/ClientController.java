package com.scrooge.clientservice.controller;

import com.scrooge.clientservice.api.ClientResponse;
import com.scrooge.clientservice.api.ClientWriteRequest;
import com.scrooge.clientservice.api.DeleteResponse;
import com.scrooge.clientservice.api.IdResponse;
import com.scrooge.clientservice.api.UpdateVerificationStatusRequest;
import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.RequestActorResolver;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.service.ClientCommand;
import java.util.List;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for client lifecycle operations.
 */
@RestController
@RequestMapping("/api/v1/clients")
@RequiredArgsConstructor
public class ClientController {
    private final ClientApplicationService applicationService;

    @PostMapping
    public ResponseEntity<IdResponse> createClient(
            @RequestBody ClientWriteRequest request,
            JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        Long clientId = applicationService.createClient(toCommand(request, null), actor);
        return ResponseEntity.status(HttpStatus.CREATED).body(new IdResponse(clientId));
    }

    @GetMapping("/{clientId}")
    public ClientResponse getClient(@PathVariable Long clientId, JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        ClientEntity entity = applicationService.getClient(clientId, actor);
        return toResponse(entity);
    }

    @GetMapping
    public List<ClientResponse> getClients(JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        return applicationService.getClients(actor).stream()
                .map(ClientController::toResponse)
                .toList();
    }

    @PatchMapping("/{clientId}")
    public IdResponse patchClient(
            @PathVariable Long clientId,
            @RequestBody ClientWriteRequest request,
            JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        Long updatedId = applicationService.updateClient(toCommand(request, clientId), actor);
        return new IdResponse(updatedId);
    }

    @PutMapping("/{clientId}")
    public IdResponse putClient(
            @PathVariable Long clientId,
            @RequestBody ClientWriteRequest request,
            JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        Long updatedId = applicationService.updateClient(toCommand(request, clientId), actor);
        return new IdResponse(updatedId);
    }

    @DeleteMapping("/{clientId}")
    public DeleteResponse deleteClient(@PathVariable Long clientId, JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        boolean deleted = applicationService.deleteClient(clientId, actor);
        return new DeleteResponse(deleted);
    }

    @PatchMapping("/{clientId}/verify")
    public ClientResponse updateVerificationStatus(
            @PathVariable Long clientId,
            @RequestBody UpdateVerificationStatusRequest request,
            JwtAuthenticationToken authentication) {
        RequestActor actor = actorFrom(authentication);
        ClientEntity updated = applicationService.updateVerificationStatus(
                clientId,
                request.getVerificationStatus(),
                actor);
        return toResponse(updated);
    }

    private static RequestActor actorFrom(JwtAuthenticationToken authentication) {
        Jwt jwt = authentication != null ? authentication.getToken() : null;
        return RequestActorResolver.fromJwt(jwt);
    }

    private static ClientCommand toCommand(ClientWriteRequest request, Long clientId) {
        ClientCommand command = new ClientCommand();
        command.setClientId(clientId);
        command.setFirstName(request.getFirstName());
        command.setLastName(request.getLastName());
        command.setDateOfBirth(request.getDateOfBirth());
        command.setGender(request.getGender());
        command.setEmail(request.getEmail());
        command.setPhone(request.getPhone());
        command.setAddress(request.getAddress());
        command.setCity(request.getCity());
        command.setState(request.getState());
        command.setCountry(request.getCountry());
        command.setPostalCode(request.getPostalCode());
        return command;
    }

    private static ClientResponse toResponse(ClientEntity entity) {
        ClientResponse response = new ClientResponse();
        response.setClientId(entity.getClientId());
        response.setFirstName(entity.getFirstName());
        response.setLastName(entity.getLastName());
        response.setDateOfBirth(entity.getDateOfBirth());
        response.setGender(entity.getGender());
        response.setEmail(entity.getEmail() == null
                ? null
                : entity.getEmail().toLowerCase(Locale.ROOT));
        response.setPhone(entity.getPhone());
        response.setAddress(entity.getAddress());
        response.setCity(entity.getCity());
        response.setState(entity.getState());
        response.setCountry(entity.getCountry());
        response.setPostalCode(entity.getPostalCode());
        response.setVerificationStatus(entity.getVerificationStatus());
        return response;
    }
}

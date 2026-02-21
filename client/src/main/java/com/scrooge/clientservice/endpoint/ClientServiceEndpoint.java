package com.scrooge.clientservice.endpoint;

import com.scrooge.clientservice.entity.ClientEntity;
import com.scrooge.clientservice.security.RequestActor;
import com.scrooge.clientservice.security.RequestActorHolder;
import com.scrooge.clientservice.service.ClientApplicationService;
import com.scrooge.clientservice.soap.Messages;
import lombok.RequiredArgsConstructor;
import org.springframework.ws.server.endpoint.annotation.Endpoint;
import org.springframework.ws.server.endpoint.annotation.PayloadRoot;
import org.springframework.ws.server.endpoint.annotation.RequestPayload;
import org.springframework.ws.server.endpoint.annotation.ResponsePayload;

/**
 * SOAP endpoint adapter for client operations. i.e. the controller in REST
 *
 * Responsibilities:
 * - Maps SOAP requests to application service calls
 * - Extracts authenticated RequestActor from security context
 * - Converts domain entities to SOAP response payloads
 *
 * Contains no business logic; all validation, ownership enforcement,
 * and state transitions are delegated to ClientApplicationService.
 * All requests require an authenticated actor.
 */
@Endpoint
@RequiredArgsConstructor
public class ClientServiceEndpoint {
    // namespace is the URL of the soap service, like the endpoint in REST
    private static final String NAMESPACE_URI = "http://scrooge.com/clientservice/schema";

    private final ClientApplicationService applicationService;

    /**
     * Handles CreateClient SOAP request.
     * - Returns generated clientId.
     */
    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "CreateClientRequest")
    @ResponsePayload
    public Messages.CreateClientResponse createClient(@RequestPayload Messages.CreateClientRequest request) {
        RequestActor actor = RequestActorHolder.getRequired();
        Long clientId = applicationService.createClient(request, actor);
        Messages.CreateClientResponse response = new Messages.CreateClientResponse();
        response.setClientId(clientId);
        return response;
    }

    /**
     * Handles GetClient SOAP request.
     * - Maps ClientEntity to SOAP response.
     */
    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "GetClientRequest")
    @ResponsePayload
    public Messages.GetClientResponse getClient(@RequestPayload Messages.GetClientRequest request) {
        RequestActor actor = RequestActorHolder.getRequired();
        ClientEntity entity = applicationService.getClient(request.getClientId(), actor);
        Messages.GetClientResponse response = new Messages.GetClientResponse();
        response.setClientId(entity.getClientId());
        response.setFirstName(entity.getFirstName());
        response.setLastName(entity.getLastName());
        response.setDateOfBirth(entity.getDateOfBirth());
        response.setGender(entity.getGender());
        response.setEmail(entity.getEmail());
        response.setPhone(entity.getPhone());
        response.setAddress(entity.getAddress());
        response.setCity(entity.getCity());
        response.setState(entity.getState());
        response.setCountry(entity.getCountry());
        response.setPostalCode(entity.getPostalCode());
        response.setVerificationStatus(entity.getVerificationStatus().name());
        return response;
    }

    /**
     * Handles UpdateClient SOAP request.
     * - Returns updated clientId.
    */
    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "UpdateClientRequest")
    @ResponsePayload
    public Messages.UpdateClientResponse updateClient(@RequestPayload Messages.UpdateClientRequest request) {
        RequestActor actor = RequestActorHolder.getRequired();
        Long clientId = applicationService.updateClient(request, actor);
        Messages.UpdateClientResponse response = new Messages.UpdateClientResponse();
        response.setClientId(clientId);
        return response;
    }

    /**
     * Handles DeleteClient SOAP request.
     * Returns a boolean true or false if the client was deleted.
     */
    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "DeleteClientRequest")
    @ResponsePayload
    public Messages.DeleteClientResponse deleteClient(@RequestPayload Messages.DeleteClientRequest request) {
        RequestActor actor = RequestActorHolder.getRequired();
        boolean deleted = applicationService.deleteClient(request.getClientId(), actor);
        Messages.DeleteClientResponse response = new Messages.DeleteClientResponse();
        response.setDeleted(deleted);
        return response;
    }

    @PayloadRoot(namespace = NAMESPACE_URI, localPart = "UpdateVerificationStatusRequest")
    @ResponsePayload
    public Messages.UpdateVerificationStatusResponse updateVerificationStatus(
            @RequestPayload Messages.UpdateVerificationStatusRequest request) {
        RequestActor actor = RequestActorHolder.getRequired();
        ClientEntity updated = applicationService.updateVerificationStatus(
                request.getClientId(),
                request.getVerificationStatus(),
                actor);
        Messages.UpdateVerificationStatusResponse response = new Messages.UpdateVerificationStatusResponse();
        response.setClientId(updated.getClientId());
        response.setVerificationStatus(updated.getVerificationStatus().name());
        return response;
    }
}

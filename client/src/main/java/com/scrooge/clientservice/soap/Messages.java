package com.scrooge.clientservice.soap;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlRootElement;
import lombok.Getter;
import lombok.Setter;

/**
 * SOAP message definitions for Client Service operations.
 *
 * These classes define the XML contract exposed via WSDL.
 * They are transport-layer DTOs and contain no business logic.
 *
 * Mapped using JAXB annotations for request/response binding.
 */
public final class Messages {
    private Messages() {
    }

    /**
     * SOAP request payload for CreateClient operation.
     * Inherits client fields from ClientPayload.
     */
    @XmlRootElement(name = "CreateClientRequest")
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class CreateClientRequest extends ClientPayload {
    }

    @XmlRootElement(name = "CreateClientResponse")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class CreateClientResponse {
        @XmlElement(required = true)
        private Long clientId;
    }

    @XmlRootElement(name = "GetClientRequest")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class GetClientRequest {
        @XmlElement(required = true)
        private Long clientId;
    }

    /**
     * SOAP response payload for GetClient operation.
     * Contains full client details.
     */
    @XmlRootElement(name = "GetClientResponse")
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class GetClientResponse extends ClientPayload {
    }

    @XmlRootElement(name = "UpdateClientRequest")
    @XmlAccessorType(XmlAccessType.FIELD)
    public static class UpdateClientRequest extends ClientPayload {
    }

    @XmlRootElement(name = "UpdateClientResponse")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class UpdateClientResponse {
        @XmlElement(required = true)
        private Long clientId;
    }

    @XmlRootElement(name = "DeleteClientRequest")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class DeleteClientRequest {
        @XmlElement(required = true)
        private Long clientId;
    }

    @XmlRootElement(name = "DeleteClientResponse")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class DeleteClientResponse {
        @XmlElement(required = true)
        private boolean deleted;
    }

    /**
     * SOAP request payload for updating client verification status.
     * verificationStatus must be PENDING, VERIFIED, or REJECTED.
     */
    @XmlRootElement(name = "UpdateVerificationStatusRequest")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class UpdateVerificationStatusRequest {
        @XmlElement(required = true)
        private Long clientId;

        @XmlElement(required = true)
        private String verificationStatus;
    }

    @XmlRootElement(name = "UpdateVerificationStatusResponse")
    @XmlAccessorType(XmlAccessType.FIELD)
    @Getter
    @Setter
    public static class UpdateVerificationStatusResponse {
        @XmlElement(required = true)
        private Long clientId;

        @XmlElement(required = true)
        private String verificationStatus;
    }
}

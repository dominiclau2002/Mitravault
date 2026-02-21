package com.scrooge.clientservice.security;

import com.scrooge.clientservice.fault.UnauthorizedException;
import jakarta.xml.soap.SOAPElement;
import jakarta.xml.soap.SOAPException;
import jakarta.xml.soap.SOAPHeader;
import jakarta.xml.soap.SOAPHeaderElement;
import java.util.Iterator;
import org.springframework.ws.soap.saaj.SaajSoapMessage;

// Extracts JWT access token from SOAP Authorization header.
public final class SoapAuthorizationHeaderExtractor {
    private static final String BEARER_PREFIX = "Bearer ";

    private SoapAuthorizationHeaderExtractor() {
    }

    /**
     * Extracts the Bearer JWT token from SOAP Authorization header.
     * Throws UnauthorizedException if header is missing, malformed,
     * or does not contain a valid Bearer token.
     */
    public static String extractBearerToken(SaajSoapMessage request) {
        try {
            SOAPHeader header = request.getSaajMessage().getSOAPHeader();
            if (header == null) {
                throw new UnauthorizedException("Missing SOAP header");
            }
            Iterator<?> iterator = header.examineAllHeaderElements();
            while (iterator.hasNext()) {
                SOAPHeaderElement element = (SOAPHeaderElement) iterator.next();
                if ("Authorization".equalsIgnoreCase(element.getLocalName())) {
                    String value = normalize(element);
                    if (value != null && value.startsWith(BEARER_PREFIX)) {
                        return value.substring(BEARER_PREFIX.length());
                    }
                }
            }
            throw new UnauthorizedException("Missing Authorization header");
        } catch (SOAPException ex) {
            throw new UnauthorizedException("Unable to parse Authorization header");
        }
    }

    // Normalizes SOAP header element value to handle framework inconsistencies and whitespace formatting.
    private static String normalize(SOAPElement element) {
        String value = element.getValue();
        if (value == null || value.isBlank()) {
            value = element.getTextContent();
        }
        return value == null ? null : value.trim();
    }
}

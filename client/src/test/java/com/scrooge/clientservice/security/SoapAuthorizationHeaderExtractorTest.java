package com.scrooge.clientservice.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.scrooge.clientservice.fault.UnauthorizedException;
import jakarta.xml.soap.MessageFactory;
import jakarta.xml.soap.SOAPEnvelope;
import jakarta.xml.soap.SOAPHeader;
import org.junit.jupiter.api.Test;
import org.springframework.ws.soap.saaj.SaajSoapMessage;

class SoapAuthorizationHeaderExtractorTest {

    @Test
    void extractsBearerTokenFromSoapHeader() throws Exception {
        SaajSoapMessage message = new SaajSoapMessage(MessageFactory.newInstance().createMessage());
        SOAPEnvelope envelope = message.getSaajMessage().getSOAPPart().getEnvelope();
        SOAPHeader header = envelope.getHeader();
        header.addHeaderElement(envelope.createName("Authorization", "auth", "urn:test"))
                .addTextNode("Bearer abc123");

        String token = SoapAuthorizationHeaderExtractor.extractBearerToken(message);
        assertEquals("abc123", token);
    }

    @Test
    void throwsWhenAuthorizationHeaderMissing() throws Exception {
        SaajSoapMessage message = new SaajSoapMessage(MessageFactory.newInstance().createMessage());
        assertThrows(UnauthorizedException.class, () -> SoapAuthorizationHeaderExtractor.extractBearerToken(message));
    }
}

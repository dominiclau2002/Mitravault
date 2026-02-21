package com.scrooge.clientservice.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "client-service.security")
public class SecurityProperties {
    private Cognito cognito = new Cognito();
    private WsSecurity wsSecurity = new WsSecurity();

    @Data
    public static class Cognito {
        private String issuerUri;
        private String audience;
        private String jwksUri;
    }

    @Data
    public static class WsSecurity {
        private boolean requireEncryption;
        private boolean inboundSignatureRequired;
        private boolean inboundTimestampRequired;

        private String securementUsername;
        private String securementPassword;

        private String keystoreLocation;
        private String keystorePassword;
        private String keystoreType = "PKCS12";
        private String keyAlias;
        private String privateKeyPassword;

        private String truststoreLocation;
        private String truststorePassword;
        private String truststoreType = "PKCS12";

        /** Signature digest algorithm (e.g. SHA-256). Default: SHA-256. */
        private String signatureDigestAlgorithm = "http://www.w3.org/2001/04/xmlenc#sha256";
        /** Symmetric encryption algorithm (e.g. AES-256). Default: AES-256. */
        private String encryptionSymAlgorithm = "http://www.w3.org/2001/04/xmlenc#aes256-cbc";
        /** Key transport algorithm. Default: RSA-OAEP (preferred over RSA 1.5). */
        private String encryptionKeyTransportAlgorithm = "http://www.w3.org/2001/04/xmlenc#rsa-oaep-mgf1p";
    }
}

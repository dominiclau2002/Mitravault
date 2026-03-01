package com.example.account.config;

import com.example.account.security.SoapAuthenticationInterceptor;
import java.io.File;
import lombok.RequiredArgsConstructor;
import java.util.List;
import java.util.Properties;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.oxm.jaxb.Jaxb2Marshaller;
import org.springframework.util.StringUtils;
import org.springframework.ws.client.core.WebServiceTemplate;
import org.springframework.ws.client.support.interceptor.ClientInterceptor;
import org.springframework.ws.config.annotation.EnableWs;
import org.springframework.ws.config.annotation.WsConfigurer;
import org.springframework.ws.server.EndpointInterceptor;
import org.springframework.ws.soap.security.wss4j2.Wss4jSecurityInterceptor;
import org.springframework.ws.soap.security.wss4j2.callback.KeyStoreCallbackHandler;
import org.springframework.ws.soap.security.wss4j2.support.CryptoFactoryBean;
import org.springframework.ws.transport.http.MessageDispatcherServlet;
import org.springframework.ws.wsdl.wsdl11.DefaultWsdl11Definition;
import org.springframework.xml.xsd.SimpleXsdSchema;
import org.springframework.xml.xsd.XsdSchema;

@EnableWs
@Configuration
@RequiredArgsConstructor
public class SoapConfig implements WsConfigurer {
    private final SoapAuthenticationInterceptor soapAuthenticationInterceptor;
    private final SecurityProperties securityProperties;

    @Bean
    public ServletRegistrationBean<MessageDispatcherServlet> messageDispatcherServlet(
            ApplicationContext applicationContext) {
        MessageDispatcherServlet servlet = new MessageDispatcherServlet();
        servlet.setApplicationContext(applicationContext);
        servlet.setTransformWsdlLocations(true);
        return new ServletRegistrationBean<>(servlet, "/ws/*");
    }

    @Bean(name = "accountService")
    public DefaultWsdl11Definition defaultWsdl11Definition(XsdSchema clientServiceSchema) {
        DefaultWsdl11Definition definition = new DefaultWsdl11Definition();
        definition.setPortTypeName("AccountServicePort");
        definition.setLocationUri("/ws");
        definition.setTargetNamespace("http://account/schema");
        definition.setSchema(clientServiceSchema);
        return definition;
    }

    @Bean
    public XsdSchema accountServiceSchema() {
        return new SimpleXsdSchema(new ClassPathResource("accounts.xsd"));
    }


    //TODO: modify to allow flexible security requirements because encryption is not always needed (only need for PII) for performance improvement
    /*
    * Wss4jSecurityInterceptor secures the SOAP endpoint with keystore, truststore, SHA-256, AES-256, RSA-OAEP.
    * Inbound and outbound are symmetric per application.yml.
    */
    private CryptoFactoryBean wsCrypto() throws Exception {
        SecurityProperties.WsSecurity ws = securityProperties.getWsSecurity();
        boolean needsCrypto = ws.isInboundSignatureRequired() || ws.isRequireEncryption();
        if (needsCrypto && (!StringUtils.hasText(ws.getKeystoreLocation()) || !StringUtils.hasText(ws.getTruststoreLocation()))) {
            throw new IllegalStateException(
                "WS-Security Signature or Encrypt is enabled but keystore/truststore are not configured. "
                    + "Set client-service.security.ws-security.keystore-location and truststore-location.");
        }
        if (!needsCrypto) {
            return null;
        }

        Properties props = new Properties();
        props.setProperty("org.apache.wss4j.crypto.provider", "org.apache.wss4j.common.crypto.Merlin");
        props.setProperty("org.apache.wss4j.crypto.merlin.keystore.file", toAbsolutePath(ws.getKeystoreLocation()));
        props.setProperty("org.apache.wss4j.crypto.merlin.keystore.password", ws.getKeystorePassword());
        props.setProperty("org.apache.wss4j.crypto.merlin.keystore.type", ws.getKeystoreType());
        if (StringUtils.hasText(ws.getKeyAlias())) {
            props.setProperty("org.apache.wss4j.crypto.merlin.keystore.alias", ws.getKeyAlias());
        }
        if (StringUtils.hasText(ws.getPrivateKeyPassword())) {
            props.setProperty("org.apache.wss4j.crypto.merlin.keystore.private.password", ws.getPrivateKeyPassword());
        }
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.file", toAbsolutePath(ws.getTruststoreLocation()));
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.password", ws.getTruststorePassword());
        props.setProperty("org.apache.wss4j.crypto.merlin.truststore.type", ws.getTruststoreType());

        CryptoFactoryBean factory = new CryptoFactoryBean();
        factory.setConfiguration(props);
        return factory;
    }

    private KeyStoreCallbackHandler wsValidationCallbackHandler() {
        SecurityProperties.WsSecurity ws = securityProperties.getWsSecurity();
        if (!StringUtils.hasText(ws.getKeystoreLocation())) {
            return null;
        }
        KeyStoreCallbackHandler handler = new KeyStoreCallbackHandler();
        handler.setPrivateKeyPassword(ws.getPrivateKeyPassword() != null ? ws.getPrivateKeyPassword() : ws.getKeystorePassword());
        return handler;
    }

    @Bean
    public Wss4jSecurityInterceptor wsSecurityInterceptor() throws Exception {
        Wss4jSecurityInterceptor interceptor = new Wss4jSecurityInterceptor();
        SecurityProperties.WsSecurity ws = securityProperties.getWsSecurity();

        // -------- Inbound validation actions (what we REQUIRE from clients) --------
        StringBuilder validation = new StringBuilder();
        if (ws.isInboundTimestampRequired()) {
            validation.append("Timestamp ");
        }
        if (ws.isInboundSignatureRequired()) {
            validation.append("Signature ");
        }
        if (ws.isRequireEncryption()) {
            validation.append("Encrypt ");
        }
        String validationActions = validation.toString().trim();
        // WSS4J throws "Unknown action defined" when actions are empty; use NoSecurity to skip
        interceptor.setValidationActions(validationActions.isEmpty() ? "NoSecurity" : validationActions);

        // -------- Outbound securement actions (what WE apply to responses) --------
        StringBuilder securement = new StringBuilder();
        if (ws.isInboundTimestampRequired()) {
            securement.append("Timestamp ");
        }
        if (ws.isInboundSignatureRequired()) {
            securement.append("Signature ");
        }
        if (ws.isRequireEncryption()) {
            securement.append("Encrypt ");
        }
        String securementActions = securement.toString().trim();
        // WSS4J throws "Unknown action defined" when actions are empty; use NoSecurity to skip
        interceptor.setSecurementActions(securementActions.isEmpty() ? "NoSecurity" : securementActions);

        interceptor.setSecurementUsername(ws.getSecurementUsername());
        interceptor.setSecurementPassword(ws.getSecurementPassword());

        if (ws.isRequireEncryption()) {
            interceptor.setSecurementEncryptionUser(ws.getSecurementUsername());
        }

        // -------- Crypto, algorithms (SHA-256, AES-256, RSA-OAEP) --------
        CryptoFactoryBean cryptoBean = wsCrypto();
        if (cryptoBean != null) {
            var crypto = cryptoBean.getObject();
            if (ws.isInboundSignatureRequired()) {
                interceptor.setValidationSignatureCrypto(crypto);
            }
            if (ws.isRequireEncryption()) {
                interceptor.setValidationDecryptionCrypto(crypto);
                KeyStoreCallbackHandler cb = wsValidationCallbackHandler();
                if (cb != null) {
                    interceptor.setValidationCallbackHandler(cb);
                }
            }
            if (ws.isInboundSignatureRequired()) {
                interceptor.setSecurementSignatureCrypto(crypto);
            }
            if (ws.isRequireEncryption()) {
                interceptor.setSecurementEncryptionCrypto(crypto);
            }

            interceptor.setSecurementSignatureDigestAlgorithm(ws.getSignatureDigestAlgorithm());
            interceptor.setSecurementEncryptionSymAlgorithm(ws.getEncryptionSymAlgorithm());
            interceptor.setSecurementEncryptionKeyTransportAlgorithm(ws.getEncryptionKeyTransportAlgorithm());
            interceptor.setAllowRSA15KeyTransportAlgorithm(false);
        }

        return interceptor;
    }

    private static String toAbsolutePath(String location) {
        if (location == null || location.isEmpty()) {
            return "";
        }
        File f = new File(location);
        if (f.isAbsolute()) {
            return f.getAbsolutePath();
        }
        return new File(System.getProperty("user.dir"), location).getAbsolutePath();
    }


    @Override
    public void addInterceptors(List<EndpointInterceptor> interceptors) {
        try {
            interceptors.add(wsSecurityInterceptor());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize WS-Security interceptor", e);
        }
        interceptors.add(soapAuthenticationInterceptor);
    }
}

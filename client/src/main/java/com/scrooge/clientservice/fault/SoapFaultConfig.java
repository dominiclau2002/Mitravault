package com.scrooge.clientservice.fault;

import java.util.Properties;
import javax.xml.namespace.QName;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.ws.soap.server.endpoint.SoapFaultDefinition;
import org.springframework.ws.soap.server.endpoint.SoapFaultMappingExceptionResolver;

@Configuration
public class SoapFaultConfig {
    //private static final QName CLIENT = new QName("http://schemas.xmlsoap.org/soap/envelope/", "Client");
    private static final QName SERVER = new QName("http://schemas.xmlsoap.org/soap/envelope/", "Server");

    @Bean
    public SoapFaultMappingExceptionResolver soapFaultResolver() {
        SoapFaultMappingExceptionResolver resolver = new SoapFaultMappingExceptionResolver();

        SoapFaultDefinition defaultDef = new SoapFaultDefinition();
        defaultDef.setFaultCode(SERVER);
        defaultDef.setFaultStringOrReason("Server.InternalError");
        resolver.setDefaultFault(defaultDef);

        Properties mappings = new Properties();
        mappings.put(UnauthorizedException.class.getName(), "CLIENT,Client.Unauthorized");
        mappings.put(ForbiddenException.class.getName(), "CLIENT,Client.Forbidden");
        mappings.put(NotFoundException.class.getName(), "CLIENT,Client.NotFound");
        mappings.put(ValidationException.class.getName(), "CLIENT,Client.ValidationError");
        mappings.put(SecurityValidationException.class.getName(), "CLIENT,Client.SecurityError");
        mappings.put("org.springframework.ws.soap.security.wss4j2.Wss4jSecurityValidationException", "CLIENT,Client.SecurityError");
        resolver.setExceptionMappings(mappings);
        resolver.setOrder(1);
        return resolver;
    }
}

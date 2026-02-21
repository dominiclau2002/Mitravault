package com.scrooge.clientservice;

import com.scrooge.clientservice.config.SecurityProperties;
import org.apache.xml.security.Init;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableConfigurationProperties(SecurityProperties.class)
@EnableScheduling
public class ClientServiceApplication {

    public static void main(String[] args) {
        // Required by WSS4J/Apache Santuario before any XML signing/encryption
        Init.init();
        SpringApplication.run(ClientServiceApplication.class, args);
    }
}

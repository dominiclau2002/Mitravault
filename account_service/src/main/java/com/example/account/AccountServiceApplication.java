package com.example.account;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.apache.xml.security.Init;

import com.example.account.config.SecurityProperties;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableConfigurationProperties(SecurityProperties.class)
@EnableScheduling
public class AccountServiceApplication {

	public static void main(String[] args) {
		Init.init();
		SpringApplication.run(AccountServiceApplication.class, args);
	}

}

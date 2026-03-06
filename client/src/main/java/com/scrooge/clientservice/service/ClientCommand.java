package com.scrooge.clientservice.service;

import java.time.LocalDate;
import lombok.Data;

/**
 * Application-layer command object for create/update client mutations.
 */
@Data
public class ClientCommand {
    private Long clientId;
    private String firstName;
    private String lastName;
    private LocalDate dateOfBirth;
    private String gender;
    private String email;
    private String phone;
    private String address;
    private String city;
    private String state;
    private String country;
    private String postalCode;
}


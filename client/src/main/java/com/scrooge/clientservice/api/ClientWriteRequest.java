package com.scrooge.clientservice.api;

import java.time.LocalDate;
import lombok.Data;

/**
 * Request DTO for create/update client operations.
 * Fields are validated by application service rules.
 */
@Data
public class ClientWriteRequest {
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


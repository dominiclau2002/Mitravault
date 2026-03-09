package com.scrooge.clientservice.api;

import com.scrooge.clientservice.entity.VerificationStatus;
import java.time.LocalDate;
import lombok.Data;

/**
 * Response DTO representing a client profile in REST responses.
 */
@Data
public class ClientResponse {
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
    private VerificationStatus verificationStatus;
}

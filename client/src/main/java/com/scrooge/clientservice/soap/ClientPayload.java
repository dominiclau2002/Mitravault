package com.scrooge.clientservice.soap;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.adapters.XmlJavaTypeAdapter;
import java.time.LocalDate;
import lombok.Data;

/**
 * Transport layer DTO for Client Service operations.
 * Contains all the fields for a client.
 */
@Data
@XmlAccessorType(XmlAccessType.FIELD)
public class ClientPayload {
    @XmlElement
    private Long clientId;
    @XmlElement
    private String firstName;
    @XmlElement
    private String lastName;
    @XmlElement
    @XmlJavaTypeAdapter(LocalDateXmlAdapter.class)
    private LocalDate dateOfBirth;
    @XmlElement
    private String gender;
    @XmlElement
    private String email;
    @XmlElement
    private String phone;
    @XmlElement
    private String address;
    @XmlElement
    private String city;
    @XmlElement
    private String state;
    @XmlElement
    private String country;
    @XmlElement
    private String postalCode;
    @XmlElement
    private String verificationStatus;
}

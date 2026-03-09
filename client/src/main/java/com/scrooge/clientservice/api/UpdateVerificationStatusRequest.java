package com.scrooge.clientservice.api;

import com.scrooge.clientservice.entity.VerificationStatus;
import lombok.Data;

/**
 * Request DTO for verification status update endpoint.
 */
@Data
public class UpdateVerificationStatusRequest {
    private VerificationStatus verificationStatus;
}

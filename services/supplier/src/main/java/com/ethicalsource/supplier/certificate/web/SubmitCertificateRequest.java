package com.ethicalsource.supplier.certificate.web;

import com.ethicalsource.supplier.certificate.CertificateStandard;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

public record SubmitCertificateRequest(
        @NotNull CertificateStandard standard,
        @NotBlank @Size(max = 64) String certificateNumber,
        @NotBlank @Size(max = 200) String issuer,
        // Case-insensitive here because the domain upper-cases before storing
        @NotEmpty @Size(max = 20) List<@NotNull @Pattern(regexp = "(?i)^[a-z][a-z_]{1,31}$") String> materials,
        @NotNull LocalDate validFrom,
        @NotNull LocalDate validTo) {

    @AssertTrue(message = "validTo must be after validFrom")
    boolean isValidToAfterValidFrom() {
        return validFrom == null || validTo == null || validTo.isAfter(validFrom);
    }
}

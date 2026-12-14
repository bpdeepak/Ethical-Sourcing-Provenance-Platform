package com.ethicalsource.compliance.rules.types;

import com.ethicalsource.compliance.rules.RuleContext;
import com.ethicalsource.compliance.rules.RuleContext.CertificateScan;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleType;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Fires for a valid certificate whose validity ends within the window. */
@Component
public class CertificateExpiring implements RuleType<CertificateExpiring.WindowParams> {

    public record WindowParams(@NotNull @Min(1) @Max(365) Integer withinDays) {}

    @Override
    public RuleTypeCode code() {
        return RuleTypeCode.CERTIFICATE_EXPIRING;
    }

    @Override
    public String description() {
        return "A valid certificate expires within the given number of days";
    }

    @Override
    public Class<? extends RuleContext> trigger() {
        return CertificateScan.class;
    }

    @Override
    public Class<WindowParams> paramsType() {
        return WindowParams.class;
    }

    @Override
    public Map<String, Object> paramsSchema() {
        return Map.of("type", "object", "required", List.of("withinDays"), "additionalProperties", false,
                "properties", Map.of("withinDays", Map.of("type", "integer", "minimum", 1, "maximum", 365)));
    }

    @Override
    public boolean affectsTrust() {
        return false;
    }

    @Override
    public Optional<RuleHit> evaluate(WindowParams params, RuleContext ctx) {
        if (!(ctx instanceof CertificateScan s) || !"VALID".equals(s.cert().status())
                || s.cert().validTo().isAfter(s.today().plusDays(params.withinDays()))) {
            return Optional.empty();
        }
        var cert = s.cert();
        return Optional.of(new RuleHit(cert.supplierId(), cert.certificateId().toString(),
                cert.standard() + " certificate of " + cert.supplierId() + " expires on " + cert.validTo(),
                Map.of("certificateId", cert.certificateId().toString(), "standard", cert.standard(),
                        "validTo", cert.validTo().toString(), "withinDays", params.withinDays())));
    }
}

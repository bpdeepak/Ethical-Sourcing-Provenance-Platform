package com.ethicalsource.compliance.rules.types;

import com.ethicalsource.compliance.rules.RuleContext;
import com.ethicalsource.compliance.rules.RuleContext.Banned;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleType;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Fires whenever a supplier is banned. */
@Component
public class SupplierBanned implements RuleType<SupplierBanned.NoParams> {

    public record NoParams() {}

    @Override
    public RuleTypeCode code() {
        return RuleTypeCode.SUPPLIER_BANNED;
    }

    @Override
    public String description() {
        return "A supplier is banned";
    }

    @Override
    public Class<? extends RuleContext> trigger() {
        return Banned.class;
    }

    @Override
    public Class<NoParams> paramsType() {
        return NoParams.class;
    }

    @Override
    public Map<String, Object> paramsSchema() {
        return Map.of("type", "object", "additionalProperties", false, "properties", Map.of());
    }

    @Override
    public boolean affectsTrust() {
        return false;
    }

    @Override
    public Optional<RuleHit> evaluate(NoParams params, RuleContext ctx) {
        if (!(ctx instanceof Banned b)) {
            return Optional.empty();
        }
        return Optional.of(new RuleHit(b.supplierId(), b.supplierId(), "Supplier " + b.supplierId() + " was banned",
                Map.of("reason", b.reason())));
    }
}

package com.ethicalsource.compliance.rules.types;

import com.ethicalsource.compliance.rules.RuleContext;
import com.ethicalsource.compliance.rules.RuleContext.TrustChanged;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleType;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Fires when a trust score crosses below the threshold, not on every change under it. */
@Component
public class TrustScoreBelow implements RuleType<TrustScoreBelow.ThresholdParams> {

    public record ThresholdParams(@NotNull @Min(0) @Max(100) Integer threshold) {}

    @Override
    public RuleTypeCode code() {
        return RuleTypeCode.TRUST_SCORE_BELOW;
    }

    @Override
    public String description() {
        return "A supplier's trust score drops below the threshold";
    }

    @Override
    public Class<? extends RuleContext> trigger() {
        return TrustChanged.class;
    }

    @Override
    public Class<ThresholdParams> paramsType() {
        return ThresholdParams.class;
    }

    @Override
    public Map<String, Object> paramsSchema() {
        return Map.of("type", "object", "required", java.util.List.of("threshold"), "additionalProperties", false,
                "properties", Map.of("threshold", Map.of("type", "integer", "minimum", 0, "maximum", 100)));
    }

    @Override
    public boolean affectsTrust() {
        return false;
    }

    @Override
    public Optional<RuleHit> evaluate(ThresholdParams params, RuleContext ctx) {
        if (!(ctx instanceof TrustChanged c) || c.now() >= params.threshold() || c.previous() < params.threshold()) {
            return Optional.empty();
        }
        return Optional.of(new RuleHit(c.supplierId(), c.supplierId(),
                "Trust score of " + c.supplierId() + " fell below " + params.threshold(),
                Map.of("previous", c.previous(), "now", c.now(), "threshold", params.threshold())));
    }
}

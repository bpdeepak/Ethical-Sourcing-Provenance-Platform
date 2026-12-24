package com.ethicalsource.compliance.rules.types;

import com.ethicalsource.compliance.rules.MassBalance;
import com.ethicalsource.compliance.rules.MassBalance.Exceeded;
import com.ethicalsource.compliance.rules.MassBalance.Line;
import com.ethicalsource.compliance.rules.MassBalance.NotApplicable;
import com.ethicalsource.compliance.rules.RuleContext;
import com.ethicalsource.compliance.rules.RuleContext.LedgerTransform;
import com.ethicalsource.compliance.rules.RuleHit;
import com.ethicalsource.compliance.rules.RuleType;
import com.ethicalsource.compliance.rules.RuleTypeCode;
import com.ethicalsource.compliance.rules.YieldReferences;
import jakarta.validation.constraints.DecimalMax;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.validation.constraints.DecimalMin;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Fires when a transformation outputs more than its inputs can yield; the only rule that affects trust. */
@Component
public class YieldExceeded implements RuleType<YieldExceeded.YieldParams> {

    private static final BigDecimal DEFAULT_TOLERANCE = new BigDecimal("5");

    public record YieldParams(@DecimalMin("0") @DecimalMax("100") BigDecimal tolerancePercent) {

        public YieldParams {
            tolerancePercent = tolerancePercent == null ? DEFAULT_TOLERANCE : tolerancePercent;
        }
    }

    // A supplier of references keeps evaluate free of database access; the bean wiring reads the table.
    private final Supplier<YieldReferences> references;

    private final MeterRegistry meters;

    public YieldExceeded(Supplier<YieldReferences> references) {
        this(references, new SimpleMeterRegistry());
    }

    @Autowired
    public YieldExceeded(Supplier<YieldReferences> references, MeterRegistry meters) {
        this.references = references;
        this.meters = meters;
    }

    @Override
    public RuleTypeCode code() {
        return RuleTypeCode.YIELD_EXCEEDED;
    }

    @Override
    public String description() {
        return "A transformation outputs more than its inputs can yield, beyond the tolerance";
    }

    @Override
    public Class<? extends RuleContext> trigger() {
        return LedgerTransform.class;
    }

    @Override
    public Class<YieldParams> paramsType() {
        return YieldParams.class;
    }

    @Override
    public Map<String, Object> paramsSchema() {
        return Map.of("type", "object", "additionalProperties", false,
                "properties", Map.of("tolerancePercent",
                        Map.of("type", "number", "minimum", 0, "maximum", 100, "default", 5)));
    }

    @Override
    public boolean affectsTrust() {
        return true;
    }

    @Override
    public Optional<RuleHit> evaluate(YieldParams params, RuleContext ctx) {
        if (!(ctx instanceof LedgerTransform t)) {
            return Optional.empty();
        }
        var payload = t.event().payload();
        if (!"TRANSFORM".equals(payload.path("ledgerType").asString(""))) {
            return Optional.empty();
        }
        var inputs = new ArrayList<Line>();
        var outputs = new ArrayList<Line>();
        var outputIds = new ArrayList<String>();
        for (JsonNode asset : payload.path("assets")) {
            var line = new Line(asset.path("material").asString(), new BigDecimal(asset.path("quantity").asString()),
                    asset.path("unit").asString());
            switch (asset.path("role").asString("")) {
                case "INPUT" -> inputs.add(line);
                case "OUTPUT" -> {
                    outputs.add(line);
                    outputIds.add(asset.path("id").asString());
                }
                default -> { }
            }
        }
        var result = MassBalance.check(inputs, outputs, references.get(), params.tolerancePercent());
        if (result instanceof NotApplicable) {
            // A silent skip would hide missing reference data from operators
            meters.counter("esp.rules.not_applicable", "rule_type", code().name()).increment();
        }
        if (!(result instanceof Exceeded e)) {
            return Optional.empty();
        }
        var supplierId = payload.path("actorSupplierId").asString(t.event().subject());
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("inputTotal", e.inputTotal().toPlainString());
        evidence.put("outputTotal", e.outputTotal().toPlainString());
        evidence.put("inputUnit", e.inputUnit());
        evidence.put("outputUnit", e.outputUnit());
        evidence.put("maxYield", e.maxYield().toPlainString());
        evidence.put("tolerancePercent", params.tolerancePercent().toPlainString());
        if (e.material() != null) {
            evidence.put("material", e.material());
            evidence.put("materialTotal", e.materialTotal().toPlainString());
        }
        evidence.put("outputAssetIds", outputIds);
        return Optional.of(new RuleHit(supplierId, t.event().eventId().toString(),
                "Output of " + supplierId + " exceeds the reference yield", evidence));
    }
}

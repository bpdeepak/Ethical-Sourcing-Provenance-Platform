package com.ethicalsource.compliance.rules;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Compares what a transformation produced with what its inputs can yield; BigDecimal throughout. */
public final class MassBalance {

    public record Line(String material, BigDecimal quantity, String unit) {}

    public sealed interface Result permits NotApplicable, Within, Exceeded {}

    public record NotApplicable(String why) implements Result {}

    public record Within() implements Result {}

    /** {@code material} names the output over its own limit, or is null when only the total breaches. */
    public record Exceeded(BigDecimal inputTotal, BigDecimal outputTotal, BigDecimal maxYield, String material,
            BigDecimal materialTotal,
            String inputUnit, String outputUnit) implements Result {}

    private record Side(BigDecimal total, String unit, Map<String, BigDecimal> byMaterial) {}

    private MassBalance() {}

    public static Result check(List<Line> inputs, List<Line> outputs, YieldReferences refs,
            BigDecimal tolerancePercent) {
        var in = side(inputs);
        var out = side(outputs);
        if (in.isEmpty() || out.isEmpty()) {
            return new NotApplicable(in.isEmpty() ? sideProblem(inputs, "inputs") : sideProblem(outputs, "outputs"));
        }
        var maxYield = largestYield(in.get(), out.get(), refs);
        if (maxYield.isEmpty()) {
            return new NotApplicable(missingPair(in.get(), out.get(), refs));
        }
        var factor = BigDecimal.ONE.add(tolerancePercent.movePointLeft(2));
        // A same-material leftover row must not lift the limit of the real product, so check each output alone
        for (var o : out.get().byMaterial().entrySet()) {
            var materialYield = largestYieldInto(o.getKey(), in.get(), out.get(), refs);
            if (o.getValue().compareTo(in.get().total().multiply(materialYield).multiply(factor)) > 0) {
                return new Exceeded(in.get().total(), out.get().total(), materialYield, o.getKey(), o.getValue(),
                        in.get().unit(),
                        out.get().unit());
            }
        }
        if (out.get().total().compareTo(in.get().total().multiply(maxYield.get()).multiply(factor)) > 0) {
            return new Exceeded(in.get().total(), out.get().total(), maxYield.get(), null, null,
                    in.get().unit(),
                    out.get().unit());
        }
        return new Within();
    }

    /** Callers have already confirmed every pair has a reference. */
    private static BigDecimal largestYieldInto(String output, Side in, Side out, YieldReferences refs) {
        return in.byMaterial().keySet().stream()
                .map(i -> refs.maxYield(i, output, in.unit(), out.unit()).orElseThrow())
                .max(BigDecimal::compareTo).orElseThrow();
    }

    private static Optional<Side> side(List<Line> lines) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        var total = BigDecimal.ZERO;
        String unit = null;
        var byMaterial = new LinkedHashMap<String, BigDecimal>();
        for (var line : lines) {
            var n = UnitDimensions.normalise(line.quantity(), line.unit());
            if (n.isEmpty() || (unit != null && !unit.equals(n.get().unit()))) {
                return Optional.empty();
            }
            unit = n.get().unit();
            total = total.add(n.get().value());
            byMaterial.merge(line.material(), n.get().value(), BigDecimal::add);
        }
        return Optional.of(new Side(total, unit, byMaterial));
    }

    private static String sideProblem(List<Line> lines, String name) {
        return lines.isEmpty() ? "No " + name : "Unknown or mixed units among " + name;
    }

    private static Optional<BigDecimal> largestYield(Side in, Side out, YieldReferences refs) {
        BigDecimal largest = null;
        for (var i : in.byMaterial().keySet()) {
            for (var o : out.byMaterial().keySet()) {
                var y = refs.maxYield(i, o, in.unit(), out.unit());
                if (y.isEmpty()) {
                    return Optional.empty();
                }
                if (largest == null || y.get().compareTo(largest) > 0) {
                    largest = y.get();
                }
            }
        }
        return Optional.ofNullable(largest);
    }

    private static String missingPair(Side in, Side out, YieldReferences refs) {
        for (var i : in.byMaterial().keySet()) {
            for (var o : out.byMaterial().keySet()) {
                if (refs.maxYield(i, o, in.unit(), out.unit()).isEmpty()) {
                    return "No reference yield for " + i + " to " + o;
                }
            }
        }
        return "No reference yield";
    }
}

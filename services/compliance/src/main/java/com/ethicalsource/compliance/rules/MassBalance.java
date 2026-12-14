package com.ethicalsource.compliance.rules;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Compares what a transformation produced with what its inputs can yield; BigDecimal throughout. */
public final class MassBalance {

    public record Line(String material, BigDecimal quantity, String unit) {}

    public sealed interface Result permits NotApplicable, Within, Exceeded {}

    public record NotApplicable(String why) implements Result {}

    public record Within() implements Result {}

    public record Exceeded(BigDecimal inputTotal, BigDecimal outputTotal, BigDecimal maxYield) implements Result {}

    private record Side(BigDecimal total, String unit, Set<String> materials) {}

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
        var limit = in.get().total().multiply(maxYield.get())
                .multiply(BigDecimal.ONE.add(tolerancePercent.movePointLeft(2)));
        if (out.get().total().compareTo(limit) > 0) {
            return new Exceeded(in.get().total(), out.get().total(), maxYield.get());
        }
        return new Within();
    }

    private static Optional<Side> side(List<Line> lines) {
        if (lines.isEmpty()) {
            return Optional.empty();
        }
        var total = BigDecimal.ZERO;
        String unit = null;
        var materials = new LinkedHashSet<String>();
        for (var line : lines) {
            var n = UnitDimensions.normalise(line.quantity(), line.unit());
            if (n.isEmpty() || (unit != null && !unit.equals(n.get().unit()))) {
                return Optional.empty();
            }
            unit = n.get().unit();
            total = total.add(n.get().value());
            materials.add(line.material());
        }
        return Optional.of(new Side(total, unit, materials));
    }

    private static String sideProblem(List<Line> lines, String name) {
        return lines.isEmpty() ? "No " + name : "Unknown or mixed units among " + name;
    }

    private static Optional<BigDecimal> largestYield(Side in, Side out, YieldReferences refs) {
        BigDecimal largest = null;
        for (var i : in.materials()) {
            for (var o : out.materials()) {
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
        for (var i : in.materials()) {
            for (var o : out.materials()) {
                if (refs.maxYield(i, o, in.unit(), out.unit()).isEmpty()) {
                    return "No reference yield for " + i + " to " + o;
                }
            }
        }
        return "No reference yield";
    }
}

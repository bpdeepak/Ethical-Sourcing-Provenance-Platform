package com.ethicalsource.compliance.rules;

import java.math.BigDecimal;
import java.util.Optional;

/** Normalises ledger units inside one dimension; mass folds g and t into kg, the rest stand alone. */
final class UnitDimensions {

    record Normalised(BigDecimal value, String unit) {}

    private UnitDimensions() {}

    static Optional<Normalised> normalise(BigDecimal quantity, String unit) {
        return switch (unit) {
            case "kg", "m", "m2", "l", "pcs" -> Optional.of(new Normalised(quantity, unit));
            case "g" -> Optional.of(new Normalised(quantity.movePointLeft(3), "kg"));
            case "t" -> Optional.of(new Normalised(quantity.movePointRight(3), "kg"));
            default -> Optional.empty();
        };
    }
}

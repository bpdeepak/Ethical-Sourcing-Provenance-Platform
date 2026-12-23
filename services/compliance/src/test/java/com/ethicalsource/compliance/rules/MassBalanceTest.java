package com.ethicalsource.compliance.rules;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.compliance.rules.MassBalance.Exceeded;
import com.ethicalsource.compliance.rules.MassBalance.Line;
import com.ethicalsource.compliance.rules.MassBalance.NotApplicable;
import com.ethicalsource.compliance.rules.MassBalance.Within;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

class MassBalanceTest {

    private static final BigDecimal FIVE_PERCENT = new BigDecimal("5");

    private final YieldReferences refs = YieldReferences.of(List.of(
            new YieldReference("COTTON", "YARN", "kg", "kg", new BigDecimal("0.85"), new BigDecimal("0.95")),
            new YieldReference("YARN", "FABRIC", "kg", "m", new BigDecimal("1.2"), new BigDecimal("1.6")),
            new YieldReference("FABRIC", "GARMENT", "m", "pcs", new BigDecimal("0.55"), new BigDecimal("0.83")),
            new YieldReference("COTTON", "COTTON", "kg", "kg", BigDecimal.ZERO, BigDecimal.ONE)));

    private static Line line(String material, String quantity, String unit) {
        return new Line(material, new BigDecimal(quantity), unit);
    }

    @Test
    void ninetyKgYarnFromHundredKgCottonIsWithin() {
        var result = MassBalance.check(List.of(line("COTTON", "100", "kg")), List.of(line("YARN", "90", "kg")), refs,
                FIVE_PERCENT);

        assertThat(result).isInstanceOf(Within.class);
    }

    @Test
    void toleranceDecidesTheBoundary() {
        var inputs = List.of(line("COTTON", "100", "kg"));

        // max = 100 * 0.95 * 1.05 = 99.75
        assertThat(MassBalance.check(inputs, List.of(line("YARN", "99", "kg")), refs, FIVE_PERCENT))
                .isInstanceOf(Within.class);
        assertThat(MassBalance.check(inputs, List.of(line("YARN", "100", "kg")), refs, FIVE_PERCENT))
                .isEqualTo(new Exceeded(new BigDecimal("100"), new BigDecimal("100"), new BigDecimal("0.95"), "YARN",
                        new BigDecimal("100"), "kg", "kg"));
    }

    @Test
    void gramsAndTonnesNormaliseToKilograms() {
        var result = MassBalance.check(List.of(line("COTTON", "500", "g"), line("COTTON", "0.1", "t")),
                List.of(line("YARN", "200", "kg")), refs, FIVE_PERCENT);

        assertThat(result).isInstanceOfSatisfying(Exceeded.class, e -> {
            assertThat(e.inputTotal()).isEqualByComparingTo("100.5");
            assertThat(e.outputTotal()).isEqualByComparingTo("200");
        });
    }

    @Test
    void differentInputAndOutputDimensionsUseTheirOwnReferenceRow() {
        var inputs = List.of(line("YARN", "100", "kg"));

        assertThat(MassBalance.check(inputs, List.of(line("FABRIC", "168", "m")), refs, FIVE_PERCENT))
                .isInstanceOf(Within.class);
        assertThat(MassBalance.check(inputs, List.of(line("FABRIC", "168.1", "m")), refs, FIVE_PERCENT))
                .isInstanceOf(Exceeded.class);
        assertThat(MassBalance.check(List.of(line("FABRIC", "100", "m")), List.of(line("GARMENT", "87", "pcs")), refs,
                FIVE_PERCENT)).isInstanceOf(Within.class);
    }

    @Test
    void mixedDimensionsOnOneSideAreNotApplicable() {
        var result = MassBalance.check(List.of(line("COTTON", "100", "kg")),
                List.of(line("YARN", "50", "kg"), line("YARN", "10", "pcs")), refs, FIVE_PERCENT);

        assertThat(result).isInstanceOf(NotApplicable.class);
    }

    @Test
    void unknownUnitIsNotApplicable() {
        var result = MassBalance.check(List.of(line("COTTON", "100", "bale")), List.of(line("YARN", "50", "kg")), refs,
                FIVE_PERCENT);

        assertThat(result).isInstanceOf(NotApplicable.class);
    }

    @Test
    void pairWithoutReferenceIsNotApplicable() {
        var result = MassBalance.check(List.of(line("COTTON", "100", "kg")),
                List.of(line("YARN", "50", "kg"), line("OFFCUT", "5", "kg")), refs, FIVE_PERCENT);

        assertThat(result).isInstanceOfSatisfying(NotApplicable.class, n -> assertThat(n.why()).contains("OFFCUT"));
    }

    @Test
    void missingSideIsNotApplicable() {
        assertThat(MassBalance.check(List.of(), List.of(line("YARN", "5", "kg")), refs, FIVE_PERCENT))
                .isInstanceOf(NotApplicable.class);
        assertThat(MassBalance.check(List.of(line("COTTON", "5", "kg")), List.of(), refs, FIVE_PERCENT))
                .isInstanceOf(NotApplicable.class);
    }

    @Test
    void leftoverOfTheInputMaterialCountsAsOutput() {
        var inputs = List.of(line("COTTON", "100", "kg"));

        // max yield is the largest present pair (COTTON to COTTON = 1.0): limit 105
        assertThat(MassBalance.check(inputs, List.of(line("YARN", "90", "kg"), line("COTTON", "15", "kg")), refs,
                FIVE_PERCENT)).isInstanceOf(Within.class);
        assertThat(MassBalance.check(inputs, List.of(line("YARN", "90", "kg"), line("COTTON", "15.5", "kg")), refs,
                FIVE_PERCENT)).isInstanceOf(Exceeded.class);
    }

    @Test
    void leftoverRowDoesNotLiftTheLimitOfTheRealProduct() {
        var inputs = List.of(line("COTTON", "100", "kg"));

        assertThat(MassBalance.check(inputs, List.of(line("YARN", "104", "kg"), line("COTTON", "1", "kg")), refs,
                FIVE_PERCENT)).isInstanceOfSatisfying(Exceeded.class, e -> assertThat(e.material()).isEqualTo("YARN"));
        assertThat(MassBalance.check(inputs, List.of(line("YARN", "95", "kg"), line("COTTON", "5", "kg")), refs,
                FIVE_PERCENT)).isInstanceOf(Within.class);
    }
}

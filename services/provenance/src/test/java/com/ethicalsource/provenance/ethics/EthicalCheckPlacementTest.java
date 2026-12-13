package com.ethicalsource.provenance.ethics;

import static org.assertj.core.api.Assertions.assertThat;

import com.ethicalsource.provenance.asset.AssetLedgerWriter;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

/** The aspect binds the first argument, so a mis-annotated method would silently skip the check. */
class EthicalCheckPlacementTest {

    @Test
    void everyCheckedWriterMethodTakesAnEthicalSubjectFirst() {
        var checked = Arrays.stream(AssetLedgerWriter.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(EthicalCheck.class)).toList();

        assertThat(checked).extracting(Method::getName).containsExactlyInAnyOrder("create", "ship", "receive",
                "transform");
        assertThat(checked).allSatisfy(m -> assertThat(EthicalSubject.class).isAssignableFrom(m.getParameterTypes()[0]));
    }
}

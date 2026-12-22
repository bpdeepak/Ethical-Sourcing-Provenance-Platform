package com.ethicalsource.compliance.rules;

import java.util.Map;
import java.util.Optional;

/** One kind of rule in the fixed catalogue; evaluation is pure so it can be tested without a database. */
public interface RuleType<P extends Record> {

    RuleTypeCode code();

    String description();

    /** The context variant that triggers this type. */
    Class<? extends RuleContext> trigger();

    Class<P> paramsType();

    /** JSON Schema of the parameters, so a client can render the form without hard-coding it. */
    Map<String, Object> paramsSchema();

    /** Whether a violation moves the supplier's trust score; only rules judging own behaviour may. */
    boolean affectsTrust();

    Optional<RuleHit> evaluate(P params, RuleContext ctx);
}

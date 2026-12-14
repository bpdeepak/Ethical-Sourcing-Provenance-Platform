package com.ethicalsource.compliance.rules;

import com.ethicalsource.compliance.rules.RuleContext.Banned;
import com.ethicalsource.compliance.rules.RuleContext.TrustChanged;
import com.ethicalsource.compliance.views.SupplierEventReceived;
import com.ethicalsource.contracts.EventTypes;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Turns supplier events into rule contexts; synchronous so a rule failure rolls the view transaction back. */
@Component
class RuleTriggers {

    private final RuleEngine engine;

    RuleTriggers(RuleEngine engine) {
        this.engine = engine;
    }

    @EventListener
    void on(SupplierEventReceived received) {
        var event = received.event();
        var p = event.payload();
        switch (event.type()) {
            case EventTypes.TRUST_SCORE_CHANGED -> engine.evaluate(new TrustChanged(p.path("supplierId").asString(),
                    p.path("previousScore").asInt(), p.path("newScore").asInt()), event.eventId());
            case EventTypes.SUPPLIER_BANNED -> engine.evaluate(
                    new Banned(p.path("supplierId").asString(), p.path("reason").asString("")), event.eventId());
            default -> { }
        }
    }
}

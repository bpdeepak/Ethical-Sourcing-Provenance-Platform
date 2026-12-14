package com.ethicalsource.compliance.rules;

import java.util.Map;

/** Officer-facing alert titles, built from the hit's evidence and the supplier's display name. */
final class RuleTitles {

    private RuleTitles() {}

    static String of(RuleTypeCode type, RuleHit hit, String supplierName) {
        Map<String, Object> e = hit.evidence();
        return switch (type) {
            case YIELD_EXCEEDED -> e.get("material") == null
                    ? "Output exceeds expected yield on transform"
                    : "Output exceeds expected yield on " + e.get("material") + " transform";
            case TRUST_SCORE_BELOW -> supplierName + " trust score fell below " + e.get("threshold");
            case SUPPLIER_BANNED -> supplierName + " was banned";
            case CERTIFICATE_EXPIRING -> e.get("standard") + " certificate of " + supplierName + " expires on "
                    + e.get("validTo");
        };
    }
}

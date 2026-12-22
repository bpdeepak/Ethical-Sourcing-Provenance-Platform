package com.ethicalsource.compliance.rules;

import java.util.Map;

/** A rule's verdict on one input: who it concerns, what makes it unique and the facts behind it. */
public record RuleHit(String supplierId, String dedupeKey, String title, Map<String, Object> evidence) {}

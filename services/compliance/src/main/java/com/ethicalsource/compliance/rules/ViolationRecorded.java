package com.ethicalsource.compliance.rules;

/** Published inside the evaluating transaction for each violation; alerts react to it. */
public record ViolationRecorded(Violation violation) {}

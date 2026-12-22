package com.ethicalsource.compliance.rules;

import java.util.UUID;
import org.springframework.data.repository.ListCrudRepository;

public interface ViolationRepository extends ListCrudRepository<Violation, UUID> {

    boolean existsByRuleIdAndDedupeKey(UUID ruleId, String dedupeKey);
}

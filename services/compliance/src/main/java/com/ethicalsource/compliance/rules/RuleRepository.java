package com.ethicalsource.compliance.rules;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.ListCrudRepository;

public interface RuleRepository extends ListCrudRepository<Rule, UUID> {

    List<Rule> findAllByOrderByCreatedAtAscIdAsc();

    List<Rule> findByEnabledTrueOrderByCreatedAtAscIdAsc();
}

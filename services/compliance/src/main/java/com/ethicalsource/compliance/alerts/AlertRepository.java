package com.ethicalsource.compliance.alerts;

import java.util.UUID;
import org.springframework.data.repository.ListCrudRepository;

public interface AlertRepository extends ListCrudRepository<Alert, UUID> {}

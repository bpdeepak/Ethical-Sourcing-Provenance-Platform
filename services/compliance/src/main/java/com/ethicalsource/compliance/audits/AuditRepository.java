package com.ethicalsource.compliance.audits;

import java.util.UUID;
import org.springframework.data.repository.ListCrudRepository;

public interface AuditRepository extends ListCrudRepository<Audit, UUID> {}

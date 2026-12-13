package com.ethicalsource.provenance.lineage;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("esp.lineage")
record LineageProperties(@DefaultValue("10000") int maxNodes, @DefaultValue("5s") Duration statementTimeout) {}

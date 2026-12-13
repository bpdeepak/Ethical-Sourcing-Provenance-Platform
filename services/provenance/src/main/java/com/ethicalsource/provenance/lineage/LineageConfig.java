package com.ethicalsource.provenance.lineage;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(LineageProperties.class)
class LineageConfig {}

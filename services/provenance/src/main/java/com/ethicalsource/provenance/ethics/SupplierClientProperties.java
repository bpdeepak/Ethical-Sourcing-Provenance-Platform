package com.ethicalsource.provenance.ethics;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("esp.supplier")
record SupplierClientProperties(String url, @DefaultValue("1s") Duration connectTimeout,
        @DefaultValue("2s") Duration readTimeout, @DefaultValue("3s") Duration gateTimeout) {}

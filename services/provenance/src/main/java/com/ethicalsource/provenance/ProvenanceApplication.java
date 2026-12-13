package com.ethicalsource.provenance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;
import org.springframework.resilience.annotation.EnableResilientMethods;

@Modulithic
@SpringBootApplication
@EnableResilientMethods
public class ProvenanceApplication {

    public static void main(String[] args) {
        SpringApplication.run(ProvenanceApplication.class, args);
    }
}

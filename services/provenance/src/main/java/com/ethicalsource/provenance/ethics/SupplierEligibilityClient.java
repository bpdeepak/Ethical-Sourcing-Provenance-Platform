package com.ethicalsource.provenance.ethics;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;

/** Calls supplier's eligibility endpoint; a 404 means the supplier is unknown. */
@HttpExchange("/api/suppliers")
public interface SupplierEligibilityClient {

    @GetExchange("/{supplierId}/eligibility")
    Eligibility check(@PathVariable("supplierId") String supplierId, @RequestParam("material") String material,
            @RequestParam(name = "site", required = false) @Nullable UUID site);
}

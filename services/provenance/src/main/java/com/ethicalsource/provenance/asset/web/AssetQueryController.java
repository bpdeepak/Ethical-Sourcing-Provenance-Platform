package com.ethicalsource.provenance.asset.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.platform.security.Role;
import com.ethicalsource.platform.web.ForbiddenException;
import com.ethicalsource.provenance.asset.AssetQueries;
import com.ethicalsource.provenance.asset.AssetQueries.AssetDetail;
import com.ethicalsource.provenance.asset.AssetQueries.AssetPage;
import com.ethicalsource.provenance.common.InvalidRequestException;
import com.ethicalsource.provenance.ledger.ChainVerifier;
import com.ethicalsource.provenance.ledger.VerifyResult;
import com.ethicalsource.provenance.lineage.LineageGraph;
import com.ethicalsource.provenance.lineage.LineageQueries;
import com.ethicalsource.provenance.lineage.TraceDirection;
import java.util.Locale;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AssetQueryController {

    private static final int MAX_DEPTH_CAP = 200;

    private final AssetQueries queries;
    private final LineageQueries lineage;
    private final ChainVerifier verifier;

    AssetQueryController(AssetQueries queries, LineageQueries lineage, ChainVerifier verifier) {
        this.queries = queries;
        this.lineage = lineage;
        this.verifier = verifier;
    }

    @GetMapping("/api/provenance/assets")
    AssetPage list(CurrentUser user, @RequestParam(required = false) String holder,
            @RequestParam(required = false) String status, @RequestParam(required = false) String material,
            @RequestParam(required = false) String madeBy, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "" + AssetQueries.DEFAULT_PAGE_SIZE) int size) {
        return queries.list(user, holder, status, material, madeBy, page, size);
    }

    @GetMapping("/api/provenance/assets/{id}")
    AssetDetail get(CurrentUser user, @PathVariable UUID id) {
        return queries.get(user, id);
    }

    @GetMapping("/api/provenance/assets/{id}/trace")
    LineageGraph trace(CurrentUser user, @PathVariable UUID id, @RequestParam(defaultValue = "back") String direction,
            @RequestParam(defaultValue = "50") int maxDepth) {
        user.requireAny(Role.OFFICER, Role.SUPPLIER);
        TraceDirection dir = parse(direction);
        if (maxDepth < 1 || maxDepth > MAX_DEPTH_CAP) {
            throw new InvalidRequestException("maxDepth must be between 1 and " + MAX_DEPTH_CAP);
        }
        if (dir == TraceDirection.FORWARD && !user.has(Role.OFFICER)) {
            throw new ForbiddenException("Forward trace is limited to officers");
        }
        queries.requireVisible(user, id);
        return queries.redactRoot(user, lineage.trace(id, dir, maxDepth));
    }

    @GetMapping("/api/provenance/assets/{id}/verify")
    VerifyResult verify(CurrentUser user, @PathVariable UUID id) {
        queries.requireVisible(user, id);
        OptionalLong cutoff = queries.historyCutoff(user, id);
        if (cutoff.isEmpty()) {
            return verifier.verify(id);
        }
        // The event count would tell a former holder how much happened after it let go.
        return verifier.verifyUpTo(id, cutoff.getAsLong()).withoutCount();
    }

    private static TraceDirection parse(String direction) {
        try {
            return TraceDirection.valueOf(direction.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("direction must be back or forward");
        }
    }
}

package com.ethicalsource.provenance.asset.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.provenance.asset.AssetCommands;
import com.ethicalsource.provenance.asset.LedgerWriteResult;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class AssetCommandController {

    private final AssetCommands commands;

    AssetCommandController(AssetCommands commands) {
        this.commands = commands;
    }

    @PostMapping("/api/provenance/assets")
    ResponseEntity<LedgerWriteResult> create(CurrentUser user, @Valid @RequestBody CreateAssetRequest body) {
        var result = commands.create(user, body);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    @PostMapping("/api/provenance/transformations")
    ResponseEntity<LedgerWriteResult> transform(CurrentUser user, @Valid @RequestBody TransformRequest body) {
        var result = commands.transform(user, body);
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    @PostMapping("/api/provenance/assets/{id}/shipments")
    LedgerWriteResult ship(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody ShipRequest body) {
        return commands.ship(user, id, body);
    }

    @PostMapping("/api/provenance/assets/{id}/receipt")
    LedgerWriteResult receive(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody ReceiveRequest body) {
        return commands.receive(user, id, body);
    }

    @PostMapping("/api/provenance/assets/{id}/shipments/cancel")
    LedgerWriteResult cancel(CurrentUser user, @PathVariable UUID id,
            @Valid @RequestBody CancelShipmentRequest body) {
        return commands.cancel(user, id, body);
    }
}

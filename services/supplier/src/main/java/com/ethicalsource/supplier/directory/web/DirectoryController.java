package com.ethicalsource.supplier.directory.web;

import com.ethicalsource.platform.security.CurrentUser;
import com.ethicalsource.supplier.directory.DirectoryEntry;
import com.ethicalsource.supplier.directory.DirectoryQueries;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/suppliers")
class DirectoryController {

    private final DirectoryQueries queries;

    DirectoryController(DirectoryQueries queries) {
        this.queries = queries;
    }

    @GetMapping("/directory")
    List<DirectoryEntry> directory(CurrentUser user, @RequestParam(required = false) String q,
            @RequestParam(required = false) @Size(max = DirectoryQueries.MAX_IDS) List<String> ids) {
        return queries.list(user, q, ids);
    }
}

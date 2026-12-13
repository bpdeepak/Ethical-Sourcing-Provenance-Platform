package com.ethicalsource.supplier.directory;

import java.util.List;

public record DirectoryEntry(String id, String name, String country, List<DirectorySite> sites) {
}

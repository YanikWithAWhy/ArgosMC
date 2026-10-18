package dev.argos.protocol.rpc;

import java.util.List;

public record CatalogResult(List<CatalogEntry> reasons) {

    public CatalogResult {
        reasons = List.copyOf(reasons);
    }
}

package com.example.demo.dto;

import java.util.List;
import java.util.Map;

public record ProfileDiscoveryResponse(
    String email,
    ResolvedUsernames resolvedUsernames,
    Map<String, PlatformResult<?>> platforms,
    String generatedAtUtc
) {
    public record ResolvedUsernames(List<String> attempted) {}
}

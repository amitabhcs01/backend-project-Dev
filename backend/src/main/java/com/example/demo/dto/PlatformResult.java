package com.example.demo.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record PlatformResult<T>(
    boolean found,
    String username,
    String profileUrl,
    String avatarUrl,
    T stats,
    String reason
) {
    public static <T> PlatformResult<T> success(String username, String profileUrl, String avatarUrl, T stats) {
        return new PlatformResult<>(true, username, profileUrl, avatarUrl, stats, null);
    }

    public static <T> PlatformResult<T> fail(String reason) {
        return new PlatformResult<>(false, null, null, null, null, reason);
    }
}

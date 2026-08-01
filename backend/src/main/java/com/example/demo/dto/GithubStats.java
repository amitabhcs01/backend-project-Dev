package com.example.demo.dto;

import java.util.List;

public record GithubStats(
    int publicRepos,
    int stars,
    int followers,
    List<String> topLanguages
) {}

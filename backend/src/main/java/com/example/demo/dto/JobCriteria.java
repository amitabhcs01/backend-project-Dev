package com.example.demo.dto;

import java.util.List;
import java.util.Map;

public record JobCriteria(
    String role,
    int minGithubRepos,
    int minGithubStars,
    int minLeetcodeSolved,
    int minCodeforcesRating,
    List<String> requiredPlatforms,
    Map<String, Double> weights
) {}

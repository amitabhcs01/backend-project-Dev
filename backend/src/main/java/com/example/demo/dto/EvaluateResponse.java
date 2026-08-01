package com.example.demo.dto;

import java.util.List;

public record EvaluateResponse(
    String email,
    int overallScore,
    String band,
    List<CriterionBreakdown> breakdown,
    String summary,
    String disclaimer
) {}

package com.example.demo.dto;

public record EvaluateRequest(
    String email,
    JobCriteria jobCriteria
) {}

package com.example.demo.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record CriterionBreakdown(
    String criterion,
    Object actual,
    Object required,
    boolean passed,
    double weight,
    String note
) {
    public static CriterionBreakdown pass(String criterion, Object actual, Object required, double weight) {
        return new CriterionBreakdown(criterion, actual, required, true, weight, null);
    }

    public static CriterionBreakdown fail(String criterion, Object actual, Object required, double weight, String note) {
        return new CriterionBreakdown(criterion, actual, required, false, weight, note);
    }
}

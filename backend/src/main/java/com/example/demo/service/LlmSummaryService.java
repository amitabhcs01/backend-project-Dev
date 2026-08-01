package com.example.demo.service;

import com.example.demo.dto.CriterionBreakdown;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class LlmSummaryService {

    private final RestClient restClient;

    public LlmSummaryService(RestClient restClient) {
        this.restClient = restClient;
    }

    public String generateSummary(String role, List<CriterionBreakdown> breakdowns, int score, String band) {
        String geminiKey = System.getenv("GEMINI_API_KEY");
        String anthropicKey = System.getenv("ANTHROPIC_API_KEY");

        String prompt = buildPrompt(role, breakdowns, score, band);

        if (geminiKey != null && !geminiKey.trim().isEmpty()) {
            try {
                return callGemini(geminiKey, prompt);
            } catch (Exception e) {
                // fallback on failure
            }
        }

        if (anthropicKey != null && !anthropicKey.trim().isEmpty()) {
            try {
                return callClaude(anthropicKey, prompt);
            } catch (Exception e) {
                // fallback on failure
            }
        }

        return generateLocalHeuristicSummary(role, breakdowns, score, band);
    }

    private String buildPrompt(String role, List<CriterionBreakdown> breakdowns, int score, String band) {
        String breakdownStr = breakdowns.stream()
                .map(b -> String.format("- %s: actual=%s, required=%s, passed=%b, note=%s",
                        b.criterion(), b.actual(), b.required(), b.passed(), b.note()))
                .collect(Collectors.joining("\n"));

        return "You are an expert technical recruiter. Write a 2 to 3 sentence technical summary assessing a candidate for a '" 
                + role + "' position. The candidate has an overall fit score of " + score + "/100 (Band: " + band + ").\n"
                + "Here is the criteria evaluation breakdown of their public coding statistics:\n"
                + breakdownStr + "\n\n"
                + "Provide only the 2-3 sentence assessment. Be objective, professional, and explain their strengths and gaps (e.g. if they have strong DSA skills but low open-source footprint, or vice versa). Do not include any greeting or conversational filler.";
    }

    private String callGemini(String apiKey, String prompt) {
        Map<String, Object> body = Map.of(
            "contents", List.of(
                Map.of("parts", List.of(
                    Map.of("text", prompt)
                ))
            )
        );

        JsonNode response = restClient.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/models/gemini-1.5-flash:generateContent?key=" + apiKey)
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response != null) {
            JsonNode textNode = response.path("candidates").get(0)
                    .path("content").path("parts").get(0).path("text");
            if (!textNode.isMissingNode()) {
                return textNode.asText().trim();
            }
        }
        throw new RuntimeException("Empty response from Gemini");
    }

    private String callClaude(String apiKey, String prompt) {
        Map<String, Object> body = Map.of(
            "model", "claude-3-5-sonnet-20241022",
            "max_tokens", 150,
            "messages", List.of(
                Map.of("role", "user", "content", prompt)
            )
        );

        JsonNode response = RestClient.builder()
                .defaultHeader("x-api-key", apiKey)
                .defaultHeader("anthropic-version", "2023-06-01")
                .defaultHeader("content-type", "application/json")
                .build()
                .post()
                .uri("https://api.anthropic.com/v1/messages")
                .body(body)
                .retrieve()
                .body(JsonNode.class);

        if (response != null) {
            JsonNode textNode = response.path("content").get(0).path("text");
            if (!textNode.isMissingNode()) {
                return textNode.asText().trim();
            }
        }
        throw new RuntimeException("Empty response from Claude");
    }

    private String generateLocalHeuristicSummary(String role, List<CriterionBreakdown> breakdowns, int score, String band) {
        if ("Insufficient Public Data".equals(band)) {
            return "This candidate has limited or no public coding activity resolved. They likely work within closed-source enterprise codebases or have private repositories, which is typical for many experienced software engineers. Human-led portfolio reviews or technical screening tests are recommended.";
        }

        boolean githubPassed = true;
        boolean leetcodePassed = true;
        boolean codeforcesPassed = true;

        for (CriterionBreakdown b : breakdowns) {
            if (!b.passed() && b.note() == null) { // only count actual score failures, not profile not founds
                if (b.criterion().contains("GitHub")) githubPassed = false;
                if (b.criterion().contains("LeetCode")) leetcodePassed = false;
                if (b.criterion().contains("Codeforces")) codeforcesPassed = false;
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append(String.format("Candidate shows a %s fit (score: %d/100) for the %s role. ", band.toLowerCase(), score, role));

        if (githubPassed && !leetcodePassed) {
            sb.append("They exhibit strong open-source contribution patterns and codebase activity on GitHub, but have solved fewer public algorithmic challenges on LeetCode. They are likely product-focused and comfortable building practical software.");
        } else if (!githubPassed && leetcodePassed) {
            sb.append("They possess excellent problem-solving and algorithmic skills demonstrated by their LeetCode activity, but show a minimal open-source presence on GitHub. They would adapt quickly to complex logical codebases, though they may lack public collaboration history.");
        } else if (githubPassed && leetcodePassed) {
            sb.append("They present a well-rounded technical footprint with strong algorithmic foundations on LeetCode and solid open-source project history on GitHub. Highly suitable for general development and architecture roles.");
        } else {
            sb.append("Their public coding activity is currently below the requested thresholds for this role. Consider evaluating their private project portfolio or assessing them through direct technical interviews.");
        }

        if (codeforcesPassed) {
            sb.append(" Their Codeforces rating indicates strong competitive programming skills and analytical aptitude.");
        }

        return sb.toString();
    }
}

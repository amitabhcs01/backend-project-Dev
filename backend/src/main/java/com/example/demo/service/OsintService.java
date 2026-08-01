package com.example.demo.service;

import com.example.demo.dto.*;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Service
public class OsintService {

    private final RestClient restClient;
    private final Executor executor;
    private final CacheManager cacheManager;
    private final LlmSummaryService llmSummaryService;

    // Resilience4j Circuit Breakers per platform
    private final CircuitBreaker githubCB;
    private final CircuitBreaker leetcodeCB;
    private final CircuitBreaker codeforcesCB;
    private final CircuitBreaker hackerrankCB;

    public OsintService(RestClient restClient, 
                        @Qualifier("osintExecutor") Executor executor,
                        CacheManager cacheManager,
                        LlmSummaryService llmSummaryService) {
        this.restClient = restClient;
        this.executor = executor;
        this.cacheManager = cacheManager;
        this.llmSummaryService = llmSummaryService;

        // Configure default Circuit Breakers
        CircuitBreakerConfig cbConfig = CircuitBreakerConfig.custom()
                .failureRateThreshold(50) // Trip if 50% of calls fail
                .minimumNumberOfCalls(5)  // Calculate rate after 5 calls
                .waitDurationInOpenState(Duration.ofSeconds(30)) // Stay open for 30s
                .build();
        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(cbConfig);

        this.githubCB = cbRegistry.circuitBreaker("github");
        this.leetcodeCB = cbRegistry.circuitBreaker("leetcode");
        this.codeforcesCB = cbRegistry.circuitBreaker("codeforces");
        this.hackerrankCB = cbRegistry.circuitBreaker("hackerrank");
    }

    @Cacheable(value = "osintCache", key = "#email", condition = "#simulateFailure == null")
    public ProfileDiscoveryResponse discover(String email, String simulateFailure) {
        List<String> candidateUsernames = deriveUsernames(email);

        // GitHub branch logic runs concurrently
        CompletableFuture<PlatformResult<GithubStats>> githubFuture = CompletableFuture.supplyAsync(() -> {
            if ("github".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated GitHub platform failure");
            }
            String verifiedGithubUsername = lookupGithubUsernameByEmail(email);
            List<String> githubCandidates = new ArrayList<>();
            if (verifiedGithubUsername != null) {
                githubCandidates.add(verifiedGithubUsername);
            }
            githubCandidates.addAll(candidateUsernames);
            return discoverGithub(githubCandidates);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)));

        // LeetCode branch logic
        CompletableFuture<PlatformResult<LeetcodeStats>> leetcodeFuture = CompletableFuture.supplyAsync(() -> {
            if ("leetcode".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated LeetCode platform failure");
            }
            return discoverLeetcode(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)));

        // Codeforces branch logic
        CompletableFuture<PlatformResult<CodeforcesStats>> codeforcesFuture = CompletableFuture.supplyAsync(() -> {
            if ("codeforces".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated Codeforces platform failure");
            }
            return discoverCodeforces(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)));

        // HackerRank branch logic
        CompletableFuture<PlatformResult<HackerRankStats>> hackerrankFuture = CompletableFuture.supplyAsync(() -> {
            if ("hackerrank".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated HackerRank platform failure");
            }
            return discoverHackerRank(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)));

        // Wait for all platforms to complete
        try {
            CompletableFuture.allOf(githubFuture, leetcodeFuture, codeforcesFuture, hackerrankFuture).join();
        } catch (Exception e) {
            // Already handled
        }

        Map<String, PlatformResult<?>> platforms = new LinkedHashMap<>();
        platforms.put("github", getFutureResultQuietly(githubFuture));
        platforms.put("leetcode", getFutureResultQuietly(leetcodeFuture));
        platforms.put("codeforces", getFutureResultQuietly(codeforcesFuture));
        platforms.put("hackerrank", getFutureResultQuietly(hackerrankFuture));

        return new ProfileDiscoveryResponse(
            email,
            new ProfileDiscoveryResponse.ResolvedUsernames(candidateUsernames),
            platforms,
            Instant.now().toString()
        );
    }

    // --- Server-Sent Events (SSE) Streaming ---
    public void discoverStream(String email, String simulateFailure, SseEmitter emitter) {
        List<String> candidateUsernames = deriveUsernames(email);

        CompletableFuture<Void> githubTask = CompletableFuture.supplyAsync(() -> {
            if ("github".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated GitHub platform failure");
            }
            String verified = lookupGithubUsernameByEmail(email);
            List<String> candidates = new ArrayList<>();
            if (verified != null) candidates.add(verified);
            candidates.addAll(candidateUsernames);
            return discoverGithub(candidates);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)))
        .thenAccept(res -> sendSseEvent(emitter, "github", res));

        CompletableFuture<Void> leetcodeTask = CompletableFuture.supplyAsync(() -> {
            if ("leetcode".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated LeetCode platform failure");
            }
            return discoverLeetcode(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)))
        .thenAccept(res -> sendSseEvent(emitter, "leetcode", res));

        CompletableFuture<Void> codeforcesTask = CompletableFuture.supplyAsync(() -> {
            if ("codeforces".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated Codeforces platform failure");
            }
            return discoverCodeforces(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)))
        .thenAccept(res -> sendSseEvent(emitter, "codeforces", res));

        CompletableFuture<Void> hackerrankTask = CompletableFuture.supplyAsync(() -> {
            if ("hackerrank".equalsIgnoreCase(simulateFailure)) {
                throw new RuntimeException("Simulated HackerRank platform failure");
            }
            return discoverHackerRank(candidateUsernames);
        }, executor)
        .orTimeout(4, TimeUnit.SECONDS)
        .exceptionally(ex -> PlatformResult.fail(getFriendlyErrorMessage(ex)))
        .thenAccept(res -> sendSseEvent(emitter, "hackerrank", res));

        CompletableFuture.allOf(githubTask, leetcodeTask, codeforcesTask, hackerrankTask)
                .whenComplete((v, ex) -> {
                    emitter.complete();
                });
    }

    private void sendSseEvent(SseEmitter emitter, String platform, PlatformResult<?> result) {
        try {
            emitter.send(SseEmitter.event().name(platform).data(result));
        } catch (Exception e) {
            // Client disconnected, ignore
        }
    }

    // --- Job-Fit Evaluation API ---
    public EvaluateResponse evaluate(EvaluateRequest request) {
        String email = request.email().trim().toLowerCase();
        JobCriteria criteria = request.jobCriteria();

        // Retrieve discover profile using local cache lookup or fresh fetch
        ProfileDiscoveryResponse profile;
        Cache cache = cacheManager.getCache("osintCache");
        if (cache != null) {
            profile = cache.get(email, ProfileDiscoveryResponse.class);
            if (profile == null) {
                profile = discover(email, null);
                cache.put(email, profile);
            }
        } else {
            profile = discover(email, null);
        }

        List<CriterionBreakdown> breakdowns = new ArrayList<>();
        double totalWeight = 0.0;
        double weightedScore = 0.0;
        boolean requiredMissing = false;

        PlatformResult<GithubStats> gh = (PlatformResult<GithubStats>) profile.platforms().get("github");
        PlatformResult<LeetcodeStats> lc = (PlatformResult<LeetcodeStats>) profile.platforms().get("leetcode");
        PlatformResult<CodeforcesStats> cf = (PlatformResult<CodeforcesStats>) profile.platforms().get("codeforces");
        PlatformResult<HackerRankStats> hr = (PlatformResult<HackerRankStats>) profile.platforms().get("hackerrank");

        // 1. GitHub Repos (split github weight)
        {
            double w = criteria.weights().getOrDefault("github", 0.0) / 2.0;
            Integer actual = (gh != null && gh.found() && gh.stats() != null) ? gh.stats().publicRepos() : null;
            int req = criteria.minGithubRepos();
            boolean passed = actual != null && actual >= req;
            String note = (gh == null || !gh.found()) ? "profile not found" : null;
            if (gh == null || !gh.found()) {
                if (criteria.requiredPlatforms().contains("github")) requiredMissing = true;
            }
            breakdowns.add(new CriterionBreakdown("GitHub repositories", actual, req, passed, w, note));
            if (actual != null && req > 0) {
                weightedScore += Math.min((double) actual / req, 1.0) * w;
            } else if (req == 0) {
                weightedScore += w;
            }
            totalWeight += w;
        }

        // 2. GitHub Stars
        {
            double w = criteria.weights().getOrDefault("github", 0.0) / 2.0;
            Integer actual = (gh != null && gh.found() && gh.stats() != null) ? gh.stats().stars() : null;
            int req = criteria.minGithubStars();
            boolean passed = actual != null && actual >= req;
            String note = (gh == null || !gh.found()) ? "profile not found" : null;
            breakdowns.add(new CriterionBreakdown("GitHub stars", actual, req, passed, w, note));
            if (actual != null && req > 0) {
                weightedScore += Math.min((double) actual / req, 1.0) * w;
            } else if (req == 0) {
                weightedScore += w;
            }
            totalWeight += w;
        }

        // 3. LeetCode Solved
        {
            double w = criteria.weights().getOrDefault("leetcode", 0.0);
            Integer actual = (lc != null && lc.found() && lc.stats() != null) ? lc.stats().totalSolved() : null;
            int req = criteria.minLeetcodeSolved();
            boolean passed = actual != null && actual >= req;
            String note = (lc == null || !lc.found()) ? "profile not found" : null;
            if (lc == null || !lc.found()) {
                if (criteria.requiredPlatforms().contains("leetcode")) requiredMissing = true;
            }
            breakdowns.add(new CriterionBreakdown("LeetCode solved", actual, req, passed, w, note));
            if (actual != null && req > 0) {
                weightedScore += Math.min((double) actual / req, 1.0) * w;
            } else if (req == 0) {
                weightedScore += w;
            }
            totalWeight += w;
        }

        // 4. Codeforces Rating
        {
            double w = criteria.weights().getOrDefault("codeforces", 0.0);
            Integer actual = (cf != null && cf.found() && cf.stats() != null) ? cf.stats().rating() : null;
            int req = criteria.minCodeforcesRating();
            boolean passed = actual != null && actual >= req;
            String note = (cf == null || !cf.found()) ? "profile not found" : null;
            if (cf == null || !cf.found()) {
                if (criteria.requiredPlatforms().contains("codeforces")) requiredMissing = true;
            }
            breakdowns.add(new CriterionBreakdown("Codeforces rating", actual, req, passed, w, note));
            if (actual != null && req > 0) {
                weightedScore += Math.min((double) actual / req, 1.0) * w;
            } else if (req == 0) {
                weightedScore += w;
            }
            totalWeight += w;
        }

        // 5. HackerRank Badges
        {
            double w = criteria.weights().getOrDefault("hackerrank", 0.0);
            Integer actual = (hr != null && hr.found() && hr.stats() != null) ? hr.stats().badges() : null;
            boolean passed = hr != null && hr.found();
            String note = (hr == null || !hr.found()) ? "profile not found" : null;
            if (hr == null || !hr.found()) {
                if (criteria.requiredPlatforms().contains("hackerrank")) requiredMissing = true;
            }
            breakdowns.add(new CriterionBreakdown("HackerRank badges", actual, 1, passed, w, note));
            if (passed) {
                weightedScore += w;
            }
            totalWeight += w;
        }

        // Compute overall normalized score
        int overallScore = (int) Math.round((weightedScore / (totalWeight > 0 ? totalWeight : 1.0)) * 100);
        String band;
        if (requiredMissing) {
            band = "Insufficient Public Data";
        } else if (overallScore >= 80) {
            band = "Strong Match";
        } else if (overallScore >= 50) {
            band = "Possible Match";
        } else {
            band = "Below Threshold";
        }

        String summary = llmSummaryService.generateSummary(criteria.role(), breakdowns, overallScore, band);
        String disclaimer = "This score reflects publicly available coding activity only. It should support, not replace, human review — absence of a public profile does not indicate lack of skill.";

        return new EvaluateResponse(email, overallScore, band, breakdowns, summary, disclaimer);
    }

    private String getFriendlyErrorMessage(Throwable ex) {
        Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
        if (cause instanceof TimeoutException) {
            return "timeout";
        }
        return cause.getMessage() != null ? cause.getMessage() : "unknown error";
    }

    private <T> PlatformResult<T> getFutureResultQuietly(CompletableFuture<PlatformResult<T>> future) {
        try {
            return future.getNow(PlatformResult.fail("incomplete"));
        } catch (Exception e) {
            return PlatformResult.fail("failed: " + e.getMessage());
        }
    }

    public List<String> deriveUsernames(String email) {
        if (email == null || !email.contains("@")) {
            return List.of();
        }
        String prefix = email.split("@")[0].toLowerCase().trim();
        List<String> candidates = new ArrayList<>();

        candidates.add(prefix);

        if (prefix.contains(".")) {
            candidates.add(prefix.replace('.', '_'));
        }

        String stripped = prefix.replaceAll("\\d+$", "");
        if (!stripped.isEmpty() && !stripped.equals(prefix)) {
            candidates.add(stripped);
            if (stripped.contains(".")) {
                candidates.add(stripped.replace('.', '_'));
            }
        }

        List<String> uniqueCandidates = new ArrayList<>();
        for (String candidate : candidates) {
            if (!uniqueCandidates.contains(candidate)) {
                uniqueCandidates.add(candidate);
            }
        }
        return uniqueCandidates;
    }

    private String lookupGithubUsernameByEmail(String email) {
        try {
            JsonNode searchResponse = restClient.get()
                    .uri("https://api.github.com/search/users?q=" + email + "+in:email")
                    .retrieve()
                    .body(JsonNode.class);

            if (searchResponse != null && searchResponse.has("total_count") && searchResponse.get("total_count").asInt(0) > 0) {
                JsonNode items = searchResponse.get("items");
                if (items != null && items.isArray() && items.size() > 0) {
                    return items.get(0).get("login").asText();
                }
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }

    // --- GitHub Discovery (with Circuit Breaker) ---
    private PlatformResult<GithubStats> discoverGithub(List<String> candidates) {
        try {
            return githubCB.executeSupplier(() -> {
                for (String username : candidates) {
                    try {
                        JsonNode userProfile = restClient.get()
                                .uri("https://api.github.com/users/" + username)
                                .retrieve()
                                .body(JsonNode.class);

                        if (userProfile != null) {
                            int publicRepos = userProfile.path("public_repos").asInt(0);
                            int followers = userProfile.path("followers").asInt(0);
                            String avatarUrl = userProfile.path("avatar_url").asText("");

                            int stars = 0;
                            Map<String, Integer> languageCount = new HashMap<>();
                            try {
                                JsonNode repos = restClient.get()
                                        .uri("https://api.github.com/users/" + username + "/repos?per_page=100")
                                        .retrieve()
                                        .body(JsonNode.class);
                                if (repos != null && repos.isArray()) {
                                    for (JsonNode repo : repos) {
                                        stars += repo.path("stargazers_count").asInt(0);
                                        String lang = repo.path("language").asText(null);
                                        if (lang != null && !lang.trim().isEmpty() && !"null".equalsIgnoreCase(lang)) {
                                            languageCount.put(lang, languageCount.getOrDefault(lang, 0) + 1);
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                // ignore
                            }

                            List<String> topLanguages = languageCount.entrySet().stream()
                                    .sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
                                    .map(Map.Entry::getKey)
                                    .limit(3)
                                    .toList();

                            return PlatformResult.success(
                                username,
                                "https://github.com/" + username,
                                avatarUrl,
                                new GithubStats(publicRepos, stars, followers, topLanguages)
                            );
                        }
                    } catch (HttpClientErrorException.NotFound e) {
                        // try next
                    }
                }
                return PlatformResult.fail("no matching user");
            });
        } catch (CallNotPermittedException e) {
            return PlatformResult.fail("platform temporarily unavailable (circuit open)");
        } catch (Exception e) {
            return PlatformResult.fail(e.getMessage());
        }
    }

    // --- LeetCode Discovery (with Circuit Breaker) ---
    private PlatformResult<LeetcodeStats> discoverLeetcode(List<String> candidates) {
        String query = "query getUserProfile($username: String!) { " +
                       "  matchedUser(username: $username) { " +
                       "    username " +
                       "    submitStats { " +
                       "      acSubmissionNum { " +
                       "        difficulty " +
                       "        count " +
                       "      } " +
                       "    } " +
                       "    tagProblemCounts { " +
                       "      advanced { tagName problemsSolved } " +
                       "      intermediate { tagName problemsSolved } " +
                       "      fundamental { tagName problemsSolved } " +
                       "    } " +
                       "  } " +
                       "}";

        try {
            return leetcodeCB.executeSupplier(() -> {
                for (String username : candidates) {
                    try {
                        Map<String, Object> body = Map.of(
                            "query", query,
                            "variables", Map.of("username", username)
                        );

                        JsonNode response = restClient.post()
                                .uri("https://leetcode.com/graphql")
                                .body(body)
                                .retrieve()
                                .body(JsonNode.class);

                        if (response != null) {
                            JsonNode data = response.get("data");
                            if (data != null && !data.isNull()) {
                                JsonNode matchedUser = data.get("matchedUser");
                                if (matchedUser != null && !matchedUser.isNull()) {
                                    JsonNode acSubmissions = matchedUser.path("submitStats").path("acSubmissionNum");
                                    int total = 0, easy = 0, medium = 0, hard = 0;

                                    if (acSubmissions.isArray()) {
                                        for (JsonNode sub : acSubmissions) {
                                            String difficulty = sub.path("difficulty").asText("");
                                            int count = sub.path("count").asInt(0);
                                            if ("All".equalsIgnoreCase(difficulty)) {
                                                total = count;
                                            } else if ("Easy".equalsIgnoreCase(difficulty)) {
                                                easy = count;
                                            } else if ("Medium".equalsIgnoreCase(difficulty)) {
                                                medium = count;
                                            } else if ("Hard".equalsIgnoreCase(difficulty)) {
                                                hard = count;
                                            }
                                        }
                                    }

                                    List<LeetcodeStats.TopicStats> topics = new ArrayList<>();
                                    JsonNode tagProblemCounts = matchedUser.path("tagProblemCounts");
                                    if (tagProblemCounts != null && !tagProblemCounts.isNull()) {
                                        addLeetcodeTopics(tagProblemCounts.path("advanced"), topics);
                                        addLeetcodeTopics(tagProblemCounts.path("intermediate"), topics);
                                        addLeetcodeTopics(tagProblemCounts.path("fundamental"), topics);
                                    }

                                    topics.sort((a, b) -> Integer.compare(b.solvedCount(), a.solvedCount()));

                                    List<LeetcodeStats.TopicStats> topTopics = topics.stream()
                                            .limit(6)
                                            .toList();

                                    return PlatformResult.success(
                                        username,
                                        "https://leetcode.com/" + username,
                                        null,
                                        new LeetcodeStats(total, easy, medium, hard, topTopics)
                                    );
                                }
                            }
                        }
                    } catch (HttpClientErrorException.NotFound e) {
                        // try next
                    }
                }
                return PlatformResult.fail("no matching user");
            });
        } catch (CallNotPermittedException e) {
            return PlatformResult.fail("platform temporarily unavailable (circuit open)");
        } catch (Exception e) {
            return PlatformResult.fail(e.getMessage());
        }
    }

    private void addLeetcodeTopics(JsonNode tagList, List<LeetcodeStats.TopicStats> topics) {
        if (tagList != null && tagList.isArray()) {
            for (JsonNode tag : tagList) {
                String name = tag.path("tagName").asText("");
                int solved = tag.path("problemsSolved").asInt(0);
                if (!name.isEmpty() && solved > 0) {
                    topics.add(new LeetcodeStats.TopicStats(name, solved));
                }
            }
        }
    }

    // --- Codeforces Discovery (with Circuit Breaker) ---
    private PlatformResult<CodeforcesStats> discoverCodeforces(List<String> candidates) {
        try {
            return codeforcesCB.executeSupplier(() -> {
                for (String username : candidates) {
                    try {
                        JsonNode response = restClient.get()
                                .uri("https://codeforces.com/api/user.info?handles=" + username)
                                .retrieve()
                                .body(JsonNode.class);

                        if (response != null && "OK".equalsIgnoreCase(response.path("status").asText())) {
                            JsonNode resultList = response.get("result");
                            if (resultList != null && resultList.isArray() && resultList.size() > 0) {
                                JsonNode user = resultList.get(0);
                                int rating = user.path("rating").asInt(0);
                                int maxRating = user.path("maxRating").asInt(0);
                                String rank = user.path("rank").asText("unranked");
                                String avatarUrl = user.path("titlePhoto").asText(user.path("avatar").asText(""));

                                return PlatformResult.success(
                                    username,
                                    "https://codeforces.com/profile/" + username,
                                    avatarUrl,
                                    new CodeforcesStats(rating, rank, maxRating)
                                );
                            }
                        }
                    } catch (HttpClientErrorException.NotFound e) {
                        // try next
                    } catch (Exception e) {
                        if (e.getMessage() != null && e.getMessage().contains("400")) {
                            continue;
                        }
                        throw e;
                    }
                }
                return PlatformResult.fail("no matching user");
            });
        } catch (CallNotPermittedException e) {
            return PlatformResult.fail("platform temporarily unavailable (circuit open)");
        } catch (Exception e) {
            return PlatformResult.fail(e.getMessage());
        }
    }

    // --- HackerRank Discovery (with Circuit Breaker) ---
    private PlatformResult<HackerRankStats> discoverHackerRank(List<String> candidates) {
        try {
            return hackerrankCB.executeSupplier(() -> {
                for (String username : candidates) {
                    try {
                        JsonNode profileResponse = restClient.get()
                                .uri("https://www.hackerrank.com/rest/hackers/" + username + "/profile")
                                .retrieve()
                                .body(JsonNode.class);

                        if (profileResponse != null && profileResponse.has("model")) {
                            JsonNode model = profileResponse.get("model");
                            String avatarUrl = model.path("avatar").asText("");
                            String school = model.path("school").asText("");
                            String country = model.path("country").asText("");

                            int badgesCount = 0;
                            int points = 0;
                            try {
                                JsonNode badgesResponse = restClient.get()
                                        .uri("https://www.hackerrank.com/rest/hackers/" + username + "/badges")
                                        .retrieve()
                                        .body(JsonNode.class);
                                if (badgesResponse != null && badgesResponse.has("models")) {
                                    JsonNode modelsList = badgesResponse.get("models");
                                    if (modelsList.isArray()) {
                                        badgesCount = modelsList.size();
                                        for (JsonNode b : modelsList) {
                                            points += b.path("solved").asInt(0);
                                        }
                                    }
                                }
                            } catch (Exception e) {
                                // ignore badges error
                            }

                            return PlatformResult.success(
                                username,
                                "https://www.hackerrank.com/profile/" + username,
                                avatarUrl,
                                new HackerRankStats(points, badgesCount, school, country)
                            );
                        }
                    } catch (HttpClientErrorException.NotFound e) {
                        // try next
                    }
                }
                return PlatformResult.fail("no matching user");
            });
        } catch (CallNotPermittedException e) {
            return PlatformResult.fail("platform temporarily unavailable (circuit open)");
        } catch (Exception e) {
            return PlatformResult.fail(e.getMessage());
        }
    }
}

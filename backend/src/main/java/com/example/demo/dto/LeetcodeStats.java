package com.example.demo.dto;

import java.util.List;

public record LeetcodeStats(
    int totalSolved,
    int easySolved,
    int mediumSolved,
    int hardSolved,
    List<TopicStats> topTopics
) {
    public record TopicStats(String topicName, int solvedCount) {}
}

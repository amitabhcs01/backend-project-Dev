package com.example.demo.config;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class RateLimitingFilter implements Filter {

    private final ConcurrentHashMap<String, TokenBucket> limiters = new ConcurrentHashMap<>();

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {}

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        
        if (request instanceof HttpServletRequest httpRequest && response instanceof HttpServletResponse httpResponse) {
            String path = httpRequest.getRequestURI();
            
            // Only rate-limit API calls
            if (path.startsWith("/api/v1/")) {
                String ip = getClientIp(httpRequest);
                TokenBucket bucket = limiters.computeIfAbsent(ip, k -> new TokenBucket());

                if (!bucket.tryConsume()) {
                    httpResponse.setStatus(429); // 429 Too Many Requests
                    httpResponse.setContentType("application/json");
                    httpResponse.getWriter().write("{\"error\":\"Too many requests. Rate limit exceeded.\"}");
                    return;
                }
            }
        }

        chain.doFilter(request, response);
    }

    @Override
    public void destroy() {}

    private String getClientIp(HttpServletRequest request) {
        String xfHeader = request.getHeader("X-Forwarded-For");
        if (xfHeader == null) {
            return request.getRemoteAddr();
        }
        return xfHeader.split(",")[0].trim();
    }

    private static class TokenBucket {
        private final double capacity = 10.0;
        private final double refillRatePerSecond = 10.0 / 60.0; // 10 tokens per 60 seconds (1 per 6 seconds)
        private double tokens = 10.0;
        private long lastRefillTime = System.nanoTime();

        public synchronized boolean tryConsume() {
            refill();
            if (tokens >= 1.0) {
                tokens -= 1.0;
                return true;
            }
            return false;
        }

        private void refill() {
            long now = System.nanoTime();
            double elapsedSeconds = (now - lastRefillTime) / 1e9;
            if (elapsedSeconds > 0) {
                tokens = Math.min(capacity, tokens + elapsedSeconds * refillRatePerSecond);
                lastRefillTime = now;
            }
        }
    }
}

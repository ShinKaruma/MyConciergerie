package com.ShinKaruma.conciergerie.network;

import java.io.IOException;

import retrofit2.Response;

public class TokenRefreshService {
    enum Outcome { REFRESHED, REJECTED, RETRY_LATER, RATE_LIMITED }

    record Result(Outcome outcome, TokenPair tokens, String retryAfter) {
        Result(Outcome outcome, TokenPair tokens) { this(outcome, tokens, null); }
    }

    private final Object throttle = new Object();
    private long blockedGeneration = -1;
    private long blockedUntil;
    private int consecutiveLimits;

    void checkRateLimit(long generation) throws RateLimitedException {
        synchronized (throttle) {
            if (generation == blockedGeneration && blockedUntil > System.currentTimeMillis()) {
                throw RateLimitedException.until(blockedUntil);
            }
        }
    }

    RateLimitedException limit(long generation, String retryAfter) {
        synchronized (throttle) {
            if (generation < blockedGeneration) return RateLimitedException.from(retryAfter, 1);
            if (generation != blockedGeneration) {
                blockedGeneration = generation;
                blockedUntil = 0;
                consecutiveLimits = 0;
            }
            blockedUntil = Math.max(blockedUntil,
                    RateLimitedException.from(retryAfter, ++consecutiveLimits).retryAtMillis());
            return RateLimitedException.until(blockedUntil);
        }
    }

    void resetRateLimit(long generation) {
        synchronized (throttle) {
            if (generation == blockedGeneration && blockedUntil <= System.currentTimeMillis()) consecutiveLimits = 0;
        }
    }

    private final AuthApi api;

    public TokenRefreshService(AuthApi api) {
        this.api = api;
    }

    Result refresh(String refreshToken) {
        try {
            Response<TokenPair> response = api.refresh(new RefreshRequest(refreshToken)).execute();
            if (response.errorBody() != null) {
                response.errorBody().close();
            }
            if (response.code() == 429) {
                return new Result(Outcome.RATE_LIMITED, null, response.headers().get("Retry-After"));
            }
            return classify(response.code(), response.body());
        } catch (IOException | RuntimeException error) {
            return new Result(Outcome.RETRY_LATER, null);
        }
    }

    static Result classify(int code, TokenPair tokens) {
        if (code == 401 || code == 403) {
            return new Result(Outcome.REJECTED, null);
        }
        if (code >= 200 && code < 300 && SessionManager.validTokens(tokens)) {
            return new Result(Outcome.REFRESHED, tokens);
        }
        return new Result(Outcome.RETRY_LATER, null);
    }
}

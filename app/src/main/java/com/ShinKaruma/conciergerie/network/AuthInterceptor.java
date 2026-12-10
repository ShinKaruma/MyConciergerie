package com.ShinKaruma.conciergerie.network;

import java.io.IOException;
import java.util.Objects;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

public class AuthInterceptor implements Interceptor {
    private final SessionManager sessions;
    private final TokenRefreshService refresh;
    private final long generation;

    public AuthInterceptor(SessionManager sessions, TokenRefreshService refresh) {
        this.sessions = sessions;
        this.refresh = refresh;
        this.generation = sessions.getSessionGeneration();
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        SessionManager.Snapshot initial = sessions.snapshot();
        if (initial.generation != generation) {
            throw new IOException("Obsolete authentication client");
        }
        refresh.checkRateLimit(initial.generation);
        if (initial.accessToken != null && JwtUtils.isExpired(initial.accessToken)) {
            String renewed = renew(initial);
            return proceed(chain, initial.generation, renewed);
        }

        Response response = proceed(chain, initial.generation, initial.accessToken);
        if (response.code() != 401 || initial.accessToken == null) {
            return response;
        }

        response.close();
        return proceed(chain, initial.generation, renew(initial));
    }

    private String renew(SessionManager.Snapshot initial) throws IOException {
        synchronized (refresh) {
            SessionManager.Snapshot current = sessions.snapshot();
            ensureCurrent(initial.generation);
            if (!Objects.equals(initial.accessToken, current.accessToken)) {
                return current.accessToken;
            }
            if (current.refreshToken == null) {
                throw new IOException("Session has no refresh token");
            }
            refresh.checkRateLimit(initial.generation);
            TokenRefreshService.Result result = refresh.refresh(current.refreshToken);
            ensureCurrent(initial.generation);
            if (result.outcome() == TokenRefreshService.Outcome.RATE_LIMITED) {
                throw refresh.limit(initial.generation, result.retryAfter());
            }
            if (result.outcome() == TokenRefreshService.Outcome.REJECTED) {
                sessions.revokeIfCurrent(current);
                throw new IOException("Session rejected by the server");
            }
            if (result.outcome() == TokenRefreshService.Outcome.REFRESHED
                    && sessions.replaceTokens(current, result.tokens())) {
                return result.tokens().getAccessToken();
            }
            throw new IOException("Token refresh is temporarily unavailable");
        }
    }

    private Response proceed(Chain chain, long generation, String token) throws IOException {
        ensureCurrent(generation);
        refresh.checkRateLimit(generation);
        Request.Builder request = chain.request().newBuilder().removeHeader("Authorization");
        if (token != null) request.header("Authorization", "Bearer " + token);

        Response response = chain.proceed(request.build());
        if (!sessions.isGenerationCurrent(generation)) {
            response.close();
            throw new IOException("Obsolete authentication session");
        }
        if (response.code() == 429) {
            String retryAfter = response.header("Retry-After");
            response.close();
            throw refresh.limit(generation, retryAfter);
        }
        if (response.isSuccessful()) refresh.resetRateLimit(generation);
        if (response.isSuccessful() && !"GET".equals(chain.request().method())) {
            sessions.recordWrite(generation);
        }
        return response;
    }

    private void ensureCurrent(long generation) throws IOException {
        if (!sessions.isGenerationCurrent(generation)) {
            throw new IOException("Obsolete authentication session");
        }
    }
}

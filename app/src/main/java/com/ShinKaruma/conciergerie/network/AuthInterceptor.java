package com.ShinKaruma.conciergerie.network;

import java.io.IOException;
import java.util.Objects;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

public class AuthInterceptor implements Interceptor {
    private final SessionManager sessionManager;
    private final TokenRefreshService refreshService;

    public AuthInterceptor(SessionManager sessionManager, TokenRefreshService refreshService) {
        this.sessionManager = sessionManager;
        this.refreshService = refreshService;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        SessionManager.Snapshot initial = sessionManager.snapshot();
        Request request = authorize(chain.request(), initial.accessToken);
        Response response = chain.proceed(request);
        try {
            ensureCurrent(initial.generation);
            if (response.code() != 401 || initial.accessToken == null) return response;

            String retryToken;
            synchronized (this) {
                SessionManager.Snapshot current = sessionManager.snapshot();
                ensureCurrent(initial.generation);
                if (current.generation != initial.generation) {
                    throw new IOException("Obsolete authentication session");
                }
                if (!Objects.equals(initial.accessToken, current.accessToken)) {
                    retryToken = current.accessToken;
                } else {
                    if (current.refreshToken == null) return response;
                    TokenPair refreshed = refreshService.refresh(current.refreshToken);
                    ensureCurrent(initial.generation);
                    if (refreshed == null) return response;
                    if (!sessionManager.replaceTokens(current, refreshed)) {
                        SessionManager.Snapshot latest = sessionManager.snapshot();
                        if (latest.generation != initial.generation
                                || Objects.equals(current.accessToken, latest.accessToken)) {
                            throw new IOException("Authentication refresh superseded");
                        }
                        retryToken = latest.accessToken;
                    } else {
                        retryToken = refreshed.getAccessToken();
                    }
                }
            }
            if (retryToken == null) return response;
            ensureCurrent(initial.generation);
            response.close();
            Response retry = chain.proceed(authorize(request, retryToken));
            if (!sessionManager.isGenerationCurrent(initial.generation)) {
                retry.close();
                throw new IOException("Obsolete authentication session");
            }
            return retry;
        } catch (IOException | RuntimeException e) {
            response.close();
            throw e;
        }
    }

    private Request authorize(Request request, String token) {
        Request.Builder builder = request.newBuilder().removeHeader("Authorization");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return builder.build();
    }

    private void ensureCurrent(long generation) throws IOException {
        if (!sessionManager.isGenerationCurrent(generation)) {
            throw new IOException("Obsolete authentication session");
        }
    }
}

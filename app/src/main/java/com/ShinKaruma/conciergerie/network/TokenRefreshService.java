package com.ShinKaruma.conciergerie.network;

import java.io.IOException;

import retrofit2.Response;

public class TokenRefreshService {
    enum Outcome { REFRESHED, REJECTED, RETRY_LATER }

    record Result(Outcome outcome, TokenPair tokens) {}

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

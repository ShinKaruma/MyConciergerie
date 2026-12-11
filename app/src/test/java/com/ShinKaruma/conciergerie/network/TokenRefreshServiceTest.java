package com.ShinKaruma.conciergerie.network;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

public class TokenRefreshServiceTest {
    @Test
    public void explicitAuthenticationFailuresRevokeSession() {
        assertEquals(TokenRefreshService.Outcome.REJECTED, TokenRefreshService.classify(401, null).outcome());
        assertEquals(TokenRefreshService.Outcome.REJECTED, TokenRefreshService.classify(403, null).outcome());
    }

    @Test
    public void serverErrorsAndIncompleteResponsesKeepSession() {
        for (int code : new int[]{200, 400, 404, 429, 500, 503}) {
            assertEquals(TokenRefreshService.Outcome.RETRY_LATER, TokenRefreshService.classify(code, null).outcome());
        }
        assertEquals(TokenRefreshService.Outcome.RETRY_LATER,
                TokenRefreshService.classify(200, new TokenPair("token", null)).outcome());
    }

    @Test
    public void completePairCanRenewSession() {
        TokenPair pair = new TokenPair("access", "refresh");
        assertEquals(TokenRefreshService.Outcome.REFRESHED, TokenRefreshService.classify(200, pair).outcome());
        assertSame(pair, TokenRefreshService.classify(200, pair).tokens());
    }
}

package com.finflow;

import com.finflow.domain.repository.ApiKeyRepository;
import com.finflow.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** The server failing while it checks credentials is its fault, not the caller's. */
class AuthFailureTest extends IntegrationTest {

    @MockitoBean
    private ApiKeyRepository apiKeys;

    @Test
    void aDatabaseFailureDuringTheKeyLookupIsAServerErrorThatRevealsNothing() {
        when(apiKeys.findByPrefixAndActive(anyString(), anyBoolean()))
                .thenThrow(new DataAccessResourceFailureException("connection to db-internal-host refused"));

        var response = api.get("/api/v1/payments", Map.of("X-API-Key", "pk_live_0123456789abcdef"));

        assertThat(response.status()).isEqualTo(500);
        assertThat(String.valueOf(response.body())).doesNotContain("db-internal-host", "Exception");
    }

    @Test
    void theErrorPageCannotBeUsedToGetRoundAuthentication() {
        assertThat(api.get("/error", Map.of()).status()).isEqualTo(401);
    }
}

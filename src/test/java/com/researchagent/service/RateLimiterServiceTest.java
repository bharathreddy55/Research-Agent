package com.researchagent.service;

import com.researchagent.repository.RunRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RateLimiterServiceTest {

    @Mock
    private RunRepository runRepository;

    private RateLimiterService rateLimiterService;

    @BeforeEach
    void setUp() {
        rateLimiterService = new RateLimiterService(runRepository);
        ReflectionTestUtils.setField(rateLimiterService, "maxConcurrentRunsPerUser", 3);
    }

    @Test
    @DisplayName("Should permit run when user has less than 3 active runs")
    void shouldPermitWhenUnderLimit() {
        when(runRepository.countByUserIdAndStatusIn(eq("user-1"), anyCollection())).thenReturn(1L);

        boolean allowed = rateLimiterService.allowRun("user-1");
        assertThat(allowed).isTrue();
    }

    @Test
    @DisplayName("Should block run when user has 3 or more active runs")
    void shouldBlockWhenAtLimit() {
        when(runRepository.countByUserIdAndStatusIn(eq("user-1"), anyCollection())).thenReturn(3L);

        boolean allowed = rateLimiterService.allowRun("user-1");
        assertThat(allowed).isFalse();
    }

    @Test
    void databaseFailureDoesNotAdmitAnotherRun() {
        when(runRepository.countByUserIdAndStatusIn(eq("user-1"), anyCollection()))
                .thenThrow(new IllegalStateException("database unavailable"));
        assertThatThrownBy(() -> rateLimiterService.allowRun("user-1"))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }
}

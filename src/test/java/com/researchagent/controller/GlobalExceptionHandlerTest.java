package com.researchagent.controller;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class GlobalExceptionHandlerTest {
    @Test
    void internalExceptionTextIsNotReturnedToCaller() {
        var response = new GlobalExceptionHandler().handleGenericException(
                new IllegalStateException("DB_PASS=example-secret"));
        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).containsEntry("error", "Internal Server Error");
        assertThat(response.getBody().toString()).doesNotContain("example-secret");
    }
}

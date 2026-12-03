package com.flashguard.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestBodyLimitFilterTest {

    private static final int LIMIT = 100;

    private final RequestBodyLimitFilter filter = new RequestBodyLimitFilter(LIMIT, new ObjectMapper());

    @Test
    void declaredLengthBelowAndAtTheLimitPasses() throws Exception {
        for (int size : new int[] {0, 1, LIMIT - 1, LIMIT}) {
            AtomicInteger read = new AtomicInteger(-1);
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(request(size, true), response, readAll(read));

            assertThat(response.getStatus()).as("size %d", size).isEqualTo(200);
            assertThat(read.get()).as("bytes read for size %d", size).isEqualTo(size);
        }
    }

    @Test
    void declaredLengthAboveTheLimitIsRejectedWithoutCallingTheApplication() throws Exception {
        AtomicInteger read = new AtomicInteger(-1);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request(LIMIT + 1, true), response, readAll(read));

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentType()).isEqualTo("application/problem+json");
        assertThat(response.getHeader("Connection")).isEqualTo("close");
        assertThat(response.getContentAsString())
                .contains("\"code\":\"PAYLOAD_TOO_LARGE\"")
                .contains("\"maxBytes\":" + LIMIT);
        assertThat(read.get()).as("application never ran").isEqualTo(-1);
    }

    @Test
    void undeclaredLengthWithinTheLimitIsReadNormally() throws Exception {
        AtomicInteger read = new AtomicInteger(-1);

        filter.doFilter(request(LIMIT, false), new MockHttpServletResponse(), readAll(read));

        assertThat(read.get()).isEqualTo(LIMIT);
    }

    @Test
    void undeclaredLengthAboveTheLimitFailsWhileReading() {
        FilterChain readsEverything = (req, res) -> req.getInputStream().readAllBytes();

        assertThatThrownBy(() -> filter.doFilter(request(LIMIT + 1, false), new MockHttpServletResponse(),
                readsEverything))
                .isInstanceOf(RequestBodyTooLargeException.class)
                .satisfies(e -> assertThat(((RequestBodyTooLargeException) e).maxBytes()).isEqualTo(LIMIT));
    }

    @Test
    void undeclaredLengthAboveTheLimitFailsThroughTheReaderToo() {
        FilterChain readsText = (req, res) -> req.getReader().lines().count();

        assertThatThrownBy(() -> filter.doFilter(request(10 * LIMIT, false), new MockHttpServletResponse(),
                readsText))
                .hasRootCauseInstanceOf(RequestBodyTooLargeException.class);
    }

    @Test
    void rejectsANonPositiveLimitAtStartup() {
        assertThatThrownBy(() -> new HttpSettings(org.springframework.util.unit.DataSize.ofBytes(0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static MockHttpServletRequest request(int size, boolean declareLength) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/orders") {
            @Override
            public long getContentLengthLong() {
                return declareLength ? super.getContentLengthLong() : -1;
            }

            @Override
            public int getContentLength() {
                return declareLength ? super.getContentLength() : -1;
            }
        };
        request.setContent("x".repeat(size).getBytes(StandardCharsets.UTF_8));
        request.setCharacterEncoding("UTF-8");
        return request;
    }

    private static FilterChain readAll(AtomicInteger read) {
        return (req, res) -> read.set(req.getInputStream().readAllBytes().length);
    }
}

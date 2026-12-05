package com.example.salaryadvance.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void generatesIdWhenAbsentAndExposesItInMdcAndHeader() throws Exception {
        AtomicReference<String> seenInChain = new AtomicReference<>();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest("GET", "/api/advances"), response,
                (req, res) -> seenInChain.set(MDC.get(CorrelationIdFilter.MDC_KEY)));

        assertThat(seenInChain.get()).matches(UUID_REGEX);
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(seenInChain.get());
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).as("MDC cleared after the request").isNull();
    }

    @Test
    void keepsSafeClientSuppliedId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/advances");
        request.addHeader(CorrelationIdFilter.HEADER, "client-trace_01.A");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> { });

        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo("client-trace_01.A");
    }

    @Test
    void replacesUnsafeOrOversizedClientIds() {
        assertThat(CorrelationIdFilter.resolve("evil\nFAKE LOG LINE")).matches(UUID_REGEX);
        assertThat(CorrelationIdFilter.resolve("a".repeat(65))).matches(UUID_REGEX);
        assertThat(CorrelationIdFilter.resolve("")).matches(UUID_REGEX);
        assertThat(CorrelationIdFilter.resolve(null)).matches(UUID_REGEX);
        assertThat(CorrelationIdFilter.resolve("a".repeat(64))).isEqualTo("a".repeat(64));
    }

    @Test
    void clearsMdcEvenWhenTheChainThrows() {
        assertThatThrownBy(() -> filter.doFilter(
                        new MockHttpServletRequest("GET", "/x"), new MockHttpServletResponse(), (req, res) -> {
                            throw new IllegalStateException("boom");
                        }))
                .hasMessage("boom");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }
}

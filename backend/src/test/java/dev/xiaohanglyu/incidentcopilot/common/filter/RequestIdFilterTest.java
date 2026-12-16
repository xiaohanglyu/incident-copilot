package dev.xiaohanglyu.incidentcopilot.common.filter;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class RequestIdFilterTest {

    private final RequestIdFilter filter = new RequestIdFilter();

    @AfterEach
    void clearLoggingContext() {
        MDC.clear();
    }

    @Test
    void setsTheRequestIdHeaderOnTheResponse() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());

        assertThat(response.getHeader(RequestId.HEADER)).isNotBlank();
    }

    @Test
    void generatesUuidV4RequestIdsWhileDatabaseKeysAreUuidV7() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), response, new MockFilterChain());

        // Random, so an ID reveals nothing about when the request came.
        assertThat(UUID.fromString(response.getHeader(RequestId.HEADER)).version()).isEqualTo(4);
    }

    @Test
    void exposesTheSameRequestIdToTheChainAndTheResponse() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        List<String> seenByChain = new ArrayList<>();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse chainResponse) {
                seenByChain.add(RequestId.current());
            }
        };

        filter.doFilter(new MockHttpServletRequest(), response, chain);

        assertThat(seenByChain).containsExactly(response.getHeader(RequestId.HEADER));
    }

    @Test
    void generatesADistinctRequestIdPerRequest() throws Exception {
        MockHttpServletResponse firstResponse = new MockHttpServletResponse();
        MockHttpServletResponse secondResponse = new MockHttpServletResponse();

        filter.doFilter(new MockHttpServletRequest(), firstResponse, new MockFilterChain());
        filter.doFilter(new MockHttpServletRequest(), secondResponse, new MockFilterChain());

        assertThat(firstResponse.getHeader(RequestId.HEADER))
                .isNotEqualTo(secondResponse.getHeader(RequestId.HEADER));
    }

    @Test
    void ignoresARequestIdSuppliedByTheClient() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestId.HEADER, "supplied-by-client");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getHeader(RequestId.HEADER)).isNotEqualTo("supplied-by-client");
    }

    @Test
    void clearsTheLoggingContextAfterTheChainFails() {
        MockFilterChain failingChain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest request, jakarta.servlet.ServletResponse response) {
                throw new IllegalStateException("handler failed");
            }
        };

        try {
            filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), failingChain);
        }
        catch (Exception expected) {
            // The filter rethrows; what matters is the state it leaves behind.
        }

        assertThat(RequestId.current()).isEmpty();
    }

    @Test
    void reportsAnEmptyRequestIdOutsideOfARequest() {
        assertThat(RequestId.current()).isEmpty();
    }
}

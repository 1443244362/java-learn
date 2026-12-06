package com.example.gatewayservice.ratelimit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class GatewayRateLimitFilterTest {

    @Test
    void allowsRequestsUpToLimitThenReturns429() throws Exception {
        GatewayRateLimitFilter filter = new GatewayRateLimitFilter(2, new ObjectMapper());

        assertThat(call(filter).getStatus()).isEqualTo(200);
        assertThat(call(filter).getStatus()).isEqualTo(200);

        MockHttpServletResponse blocked = call(filter);
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("1");
        assertThat(blocked.getContentAsString()).contains("RATE_LIMITED");
    }

    private MockHttpServletResponse call(GatewayRateLimitFilter filter) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders/1");
        request.setRemoteAddr("10.0.0.8");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}

package dev.xiaohanglyu.incidentcopilot.common.exception;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import dev.xiaohanglyu.incidentcopilot.common.filter.RequestId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every endpoint requires a signed-in user (see 002 Authentication), so the requests run
 * as one, and writes carry a CSRF token. Security itself is tested elsewhere.
 */
@WebMvcTest(controllers = TestSupportController.class)
@WithMockUser
class ApiErrorHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    private ListAppender<ILoggingEvent> logAppender;

    @BeforeEach
    void captureLogs() {
        logAppender = new ListAppender<>();
        logAppender.start();
        handlerLogger().addAppender(logAppender);
    }

    @AfterEach
    void stopCapturingLogs() {
        handlerLogger().detachAppender(logAppender);
        logAppender.stop();
    }

    @Test
    void acceptsARequestThatSatisfiesEveryConstraint() throws Exception {
        mockMvc.perform(post("/test-support/incidents").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "Checkout latency", "severity": 1}
                        """))
                .andExpect(status().isOk())
                .andExpect(content().string("Checkout latency"));
    }

    @Test
    void returnsFieldErrorsWhenTheBodyFailsValidation() throws Exception {
        mockMvc.perform(post("/test-support/incidents").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"title": "  ", "severity": 0}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiErrorHandler.VALIDATION_FAILED))
                .andExpect(jsonPath("$.message").value("Request validation failed."))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors[*].field", containsInAnyOrder("title", "severity")))
                .andExpect(jsonPath("$.fieldErrors[*].message").isNotEmpty());
    }

    @Test
    void returnsFieldErrorsWhenAQueryParameterFailsValidation() throws Exception {
        mockMvc.perform(get("/test-support/incidents").param("pageSize", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiErrorHandler.VALIDATION_FAILED))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("pageSize"));
    }

    @Test
    void acceptsTheLowestValidQueryParameterValue() throws Exception {
        mockMvc.perform(get("/test-support/incidents").param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(content().string("1"));
    }

    @Test
    void returnsBadRequestWithoutFieldErrorsWhenTheBodyCannotBeRead() throws Exception {
        mockMvc.perform(post("/test-support/incidents").with(csrf())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ApiException.INVALID_REQUEST))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void returnsAGenericServerErrorWhenTheHandlerThrows() throws Exception {
        mockMvc.perform(get("/test-support/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(ApiErrorHandler.INTERNAL_ERROR))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."))
                .andExpect(jsonPath("$.requestId").isNotEmpty())
                .andExpect(jsonPath("$.fieldErrors").doesNotExist());
    }

    @Test
    void keepsExceptionDetailOutOfTheErrorResponse() throws Exception {
        MvcResult mvcResult = mockMvc.perform(get("/test-support/failure")).andReturn();

        assertThat(mvcResult.getResponse().getContentAsString())
                .doesNotContain("hunter2")
                .doesNotContain("IllegalStateException")
                .doesNotContain("java.lang")
                .doesNotContain("dev.xiaohanglyu");
    }

    @Test
    void writesTheExceptionDetailToTheLogsInstead() throws Exception {
        mockMvc.perform(get("/test-support/failure"));

        assertThat(logAppender.list)
                .anySatisfy(event -> assertThat(event.getThrowableProxy().getMessage()).contains("hunter2"));
    }

    @Test
    void returnsTheRequestIdHeaderOnSuccessAndOnFailure() throws Exception {
        mockMvc.perform(get("/test-support/echo"))
                .andExpect(status().isOk())
                .andExpect(header().exists(RequestId.HEADER));
        mockMvc.perform(get("/test-support/failure"))
                .andExpect(status().isInternalServerError())
                .andExpect(header().exists(RequestId.HEADER));
    }

    @Test
    void returnsADistinctRequestIdPerRequest() throws Exception {
        String first = requestIdOf(mockMvc.perform(get("/test-support/echo")).andReturn());
        String second = requestIdOf(mockMvc.perform(get("/test-support/echo")).andReturn());

        assertThat(first).isNotBlank().isNotEqualTo(second);
    }

    @Test
    void reportsTheSameRequestIdInTheHeaderTheBodyAndTheLogs() throws Exception {
        MvcResult mvcResult = mockMvc.perform(get("/test-support/failure")).andReturn();

        String requestId = requestIdOf(mvcResult);
        assertThat(mvcResult.getResponse().getContentAsString()).contains("\"requestId\":\"" + requestId + "\"");
        assertThat(mdcRequestIdsOf(logAppender.list)).contains(requestId);
    }

    private static String requestIdOf(MvcResult mvcResult) {
        MockHttpServletResponse response = mvcResult.getResponse();
        return response.getHeader(RequestId.HEADER);
    }

    private static List<String> mdcRequestIdsOf(List<ILoggingEvent> events) {
        return events.stream().map(event -> event.getMDCPropertyMap().get(RequestId.MDC_KEY)).toList();
    }

    private static Logger handlerLogger() {
        return (Logger) LoggerFactory.getLogger(ApiErrorHandler.class);
    }
}

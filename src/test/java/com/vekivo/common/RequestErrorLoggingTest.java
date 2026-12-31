package com.vekivo.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

class RequestErrorLoggingTest {
    @RestController
    static class Probe {
        @GetMapping("/things/{id}")
        String thing(@PathVariable int id) {
            MDC.put("userId", "u-1"); // stands in for JwtAuthenticationFilter, which runs inside the logging filter
            if (id == 0) throw new IllegalStateException("boom");
            return "ok";
        }
    }

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Probe())
            .setControllerAdvice(new ApiExceptionHandler())
            .addFilters(new RequestLoggingFilter())
            .build();

    @Test
    void springClientErrorsKeepTheirStatusAndUnexpectedOnesAreGeneric500() throws Exception {
        mvc.perform(get("/things/abc")).andExpect(status().isBadRequest());
        mvc.perform(post("/things/1")).andExpect(status().isMethodNotAllowed()).andExpect(header().exists("Allow"));
        mvc.perform(get("/things/0")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("Something went wrong"));
    }

    @Test
    void accessLineCarriesUserIdAndRouteTemplate() throws Exception {
        Logger logger = (Logger) LoggerFactory.getLogger(RequestLoggingFilter.class);
        ListAppender<ILoggingEvent> lines = new ListAppender<>() {
            @Override
            protected void append(ILoggingEvent event) {
                event.prepareForDeferredProcessing(); // snapshot MDC before the filter clears it
                super.append(event);
            }
        };
        lines.start();
        logger.addAppender(lines);
        try {
            mvc.perform(get("/things/7?q=private")).andExpect(header().exists("X-Request-Id"));
        } finally {
            logger.detachAppender(lines);
        }

        ILoggingEvent line = lines.list.getFirst();
        var fields = line.getKeyValuePairs().stream().collect(Collectors.toMap(p -> p.key, p -> p.value));
        assertEquals("u-1", line.getMDCPropertyMap().get("userId"));
        assertEquals("/things/{id}", fields.get("route"));
        assertEquals("/things/7", fields.get("path"));
        assertEquals(200, fields.get("status"));
    }
}

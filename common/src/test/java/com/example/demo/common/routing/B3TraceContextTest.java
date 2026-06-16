package com.example.demo.common.routing;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class B3TraceContextTest {

    @Test
    void nextSpanPreservesTraceAndUsesIncomingSpanAsParent() {
        Map<String, String> incoming = Map.of(
                RoutingContext.B3_TRACE_ID_HEADER, "463ac35c9f6413ad48485a3953bb6124",
                RoutingContext.B3_SPAN_ID_HEADER, "a2fb4a1d1a96d312",
                RoutingContext.B3_SAMPLED_HEADER, "1"
        );

        B3TraceContext span = B3TraceContext.nextSpan(incoming::get);

        assertEquals("463ac35c9f6413ad48485a3953bb6124", span.getTraceId());
        assertEquals("a2fb4a1d1a96d312", span.getParentSpanId());
        assertEquals("1", span.getSampled());
        assertTrue(span.getSpanId().matches("[0-9a-f]{16}"));
        assertNotEquals("a2fb4a1d1a96d312", span.getSpanId());
    }

    @Test
    void nextSpanGeneratesRootTraceWhenHeadersAreMissing() {
        B3TraceContext span = B3TraceContext.nextSpan(name -> null);

        assertTrue(span.getTraceId().matches("[0-9a-f]{32}"));
        assertTrue(span.getSpanId().matches("[0-9a-f]{16}"));
        assertNull(span.getParentSpanId());
    }

    @Test
    void nextSpanCanReadSingleB3HeaderAndWritesMultipleHeaders() {
        B3TraceContext span = B3TraceContext.nextSpan(header -> {
            if (RoutingContext.B3_SINGLE_HEADER.equals(header)) {
                return "463ac35c9f6413ad48485a3953bb6124-a2fb4a1d1a96d312-d";
            }
            return null;
        });

        Map<String, String> headers = span.toHeaders();

        assertEquals("463ac35c9f6413ad48485a3953bb6124", headers.get(RoutingContext.B3_TRACE_ID_HEADER));
        assertEquals("a2fb4a1d1a96d312", headers.get(RoutingContext.B3_PARENT_SPAN_ID_HEADER));
        assertEquals("1", headers.get(RoutingContext.B3_FLAGS_HEADER));
        assertEquals(span.getSpanId(), headers.get(RoutingContext.B3_SPAN_ID_HEADER));
        assertEquals(
                "463ac35c9f6413ad48485a3953bb6124-" + span.getSpanId() + "-d-a2fb4a1d1a96d312",
                headers.get(RoutingContext.B3_SINGLE_HEADER)
        );
    }
}

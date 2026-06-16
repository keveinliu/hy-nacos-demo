package com.example.demo.common.routing;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

public final class B3TraceContext {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private final String traceId;
    private final String spanId;
    private final String parentSpanId;
    private final String sampled;
    private final String flags;

    private B3TraceContext(String traceId, String spanId, String parentSpanId, String sampled, String flags) {
        this.traceId = traceId;
        this.spanId = spanId;
        this.parentSpanId = parentSpanId;
        this.sampled = sampled;
        this.flags = flags;
    }

    public static B3TraceContext nextSpan(Function<String, String> headerLookup) {
        SingleB3 singleB3 = SingleB3.parse(headerLookup.apply(RoutingContext.B3_SINGLE_HEADER));
        String traceId = firstNonBlank(headerLookup.apply(RoutingContext.B3_TRACE_ID_HEADER), singleB3.traceId, randomHex(16));
        String parentSpanId = firstNonBlank(headerLookup.apply(RoutingContext.B3_SPAN_ID_HEADER), singleB3.spanId);
        String sampled = firstNonBlank(headerLookup.apply(RoutingContext.B3_SAMPLED_HEADER), singleB3.sampled);
        String flags = firstNonBlank(headerLookup.apply(RoutingContext.B3_FLAGS_HEADER), singleB3.flags);
        return new B3TraceContext(traceId, randomHex(8), parentSpanId, sampled, flags);
    }

    public Map<String, String> toHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(RoutingContext.B3_TRACE_ID_HEADER, traceId);
        headers.put(RoutingContext.B3_SPAN_ID_HEADER, spanId);
        putIfNotBlank(headers, RoutingContext.B3_PARENT_SPAN_ID_HEADER, parentSpanId);
        putIfNotBlank(headers, RoutingContext.B3_SAMPLED_HEADER, sampled);
        putIfNotBlank(headers, RoutingContext.B3_FLAGS_HEADER, flags);
        putIfNotBlank(headers, RoutingContext.B3_SINGLE_HEADER, singleHeaderValue());
        return headers;
    }

    public String getTraceId() {
        return traceId;
    }

    public String getSpanId() {
        return spanId;
    }

    public String getParentSpanId() {
        return parentSpanId;
    }

    public String getSampled() {
        return sampled;
    }

    public String getFlags() {
        return flags;
    }

    private String singleHeaderValue() {
        StringBuilder builder = new StringBuilder(traceId).append('-').append(spanId);
        String samplingState = "1".equals(flags) ? "d" : sampled;
        if (samplingState != null) {
            builder.append('-').append(samplingState);
        }
        if (parentSpanId != null && samplingState != null) {
            builder.append('-').append(parentSpanId);
        }
        return builder.toString();
    }

    private static void putIfNotBlank(Map<String, String> headers, String name, String value) {
        if (value != null && !value.isEmpty()) {
            headers.put(name, value);
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            String trimmed = trimToNull(value);
            if (trimmed != null) {
                return trimmed;
            }
        }
        return null;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String randomHex(int bytes) {
        byte[] random = new byte[bytes];
        RANDOM.nextBytes(random);
        char[] encoded = new char[bytes * 2];
        for (int i = 0; i < random.length; i++) {
            int value = random[i] & 0xff;
            encoded[i * 2] = HEX[value >>> 4];
            encoded[i * 2 + 1] = HEX[value & 0x0f];
        }
        return new String(encoded);
    }

    private static final class SingleB3 {
        private final String traceId;
        private final String spanId;
        private final String sampled;
        private final String flags;

        private SingleB3(String traceId, String spanId, String sampled, String flags) {
            this.traceId = traceId;
            this.spanId = spanId;
            this.sampled = sampled;
            this.flags = flags;
        }

        private static SingleB3 parse(String value) {
            String trimmed = trimToNull(value);
            if (trimmed == null) {
                return new SingleB3(null, null, null, null);
            }
            if ("0".equals(trimmed) || "1".equals(trimmed)) {
                return new SingleB3(null, null, trimmed, null);
            }
            if ("d".equals(trimmed)) {
                return new SingleB3(null, null, null, "1");
            }
            String[] parts = trimmed.split("-");
            String traceId = parts.length > 0 ? parts[0] : null;
            String spanId = parts.length > 1 ? parts[1] : null;
            String sampled = null;
            String flags = null;
            if (parts.length > 2) {
                if ("d".equals(parts[2])) {
                    flags = "1";
                } else {
                    sampled = parts[2];
                }
            }
            return new SingleB3(traceId, spanId, sampled, flags);
        }
    }
}

package com.example.demo.common.routing;

import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Function;

public final class HttpHeaderPropagation {

    private HttpHeaderPropagation() {
    }

    public static void writeRoutingHeaders(Function<String, String> headerLookup, BiConsumer<String, String> headerWriter) {
        writeIfPresent(headerWriter, RoutingContext.UNIT_HEADER, headerLookup.apply(RoutingContext.UNIT_HEADER));
        writeIfPresent(headerWriter, RoutingContext.IDC_HEADER, headerLookup.apply(RoutingContext.IDC_HEADER));
    }

    public static void writeB3Headers(B3TraceContext span, BiConsumer<String, String> headerWriter) {
        for (Map.Entry<String, String> header : span.toHeaders().entrySet()) {
            writeIfPresent(headerWriter, header.getKey(), header.getValue());
        }
    }

    private static void writeIfPresent(BiConsumer<String, String> headerWriter, String name, String value) {
        if (value != null && !value.isEmpty()) {
            headerWriter.accept(name, value);
        }
    }
}

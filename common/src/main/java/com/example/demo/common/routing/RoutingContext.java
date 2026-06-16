package com.example.demo.common.routing;

/**
 * Header name constants propagated through the HTTP call chain.
 */
public final class RoutingContext {

    public static final String UNIT_HEADER = "x-routing-unit";
    public static final String IDC_HEADER = "x-routing-idc";
    public static final String B3_TRACE_ID_HEADER = "x-b3-traceid";
    public static final String B3_SPAN_ID_HEADER = "x-b3-spanid";
    public static final String B3_PARENT_SPAN_ID_HEADER = "x-b3-parentspanid";
    public static final String B3_SAMPLED_HEADER = "x-b3-sampled";
    public static final String B3_FLAGS_HEADER = "x-b3-flags";
    public static final String B3_SINGLE_HEADER = "b3";

    private RoutingContext() {
    }
}

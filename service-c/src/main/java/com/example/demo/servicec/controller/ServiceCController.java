package com.example.demo.servicec.controller;

import com.example.demo.common.routing.B3TraceContext;
import com.example.demo.common.routing.RoutingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ServiceCController {

    private static final Logger log = LoggerFactory.getLogger(ServiceCController.class);

    @GetMapping("/process")
    public ResponseEntity<Map<String, String>> process(
            @RequestParam(defaultValue = "world") String name,
            HttpServletRequest request) {

        String unit = request.getHeader(RoutingContext.UNIT_HEADER);
        String idc  = request.getHeader(RoutingContext.IDC_HEADER);

        log.info("ServiceC HTTP: name={}, unit={}, idc={}", name, unit, idc);

        B3TraceContext span = B3TraceContext.nextSpan(request::getHeader);
        log.info("ServiceC span: traceId={}, spanId={}, parentSpanId={}",
                span.getTraceId(), span.getSpanId(), span.getParentSpanId());

        Map<String, String> result = new HashMap<>();
        result.put("message", "Hello from Service C, name=" + name);
        result.put("fromService", "service-c");
        result.put("trace", "C");
        result.put("routingUnit", unit != null ? unit : "");
        result.put("routingIdc", idc != null ? idc : "");
        result.put("b3TraceId", span.getTraceId());
        result.put("b3SpanId", span.getSpanId());
        result.put("b3ParentSpanId", span.getParentSpanId() != null ? span.getParentSpanId() : "");
        return ResponseEntity.ok(result);
    }

    @GetMapping("/info")
    public ResponseEntity<Map<String, String>> info() {
        Map<String, String> info = new HashMap<>();
        info.put("service", "service-c");
        info.put("unit", System.getenv().getOrDefault("ROUTING_UNIT", ""));
        info.put("idc",  System.getenv().getOrDefault("ROUTING_IDC", ""));
        return ResponseEntity.ok(info);
    }
}

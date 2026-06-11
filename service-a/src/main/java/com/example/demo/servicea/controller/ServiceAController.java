package com.example.demo.servicea.controller;

import com.example.demo.common.ServiceHelper;
import com.example.demo.common.api.ServiceBApi;
import com.example.demo.common.api.ServiceDApi;
import com.example.demo.common.proto.ServiceRequest;
import com.example.demo.common.proto.ServiceResponse;
import com.example.demo.common.routing.RoutingConstants;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestTemplate;

import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ServiceAController {

    private static final Logger log = LoggerFactory.getLogger(ServiceAController.class);

    @DubboReference(check = false)
    private ServiceBApi serviceBApi;

    @DubboReference(check = false)
    private ServiceDApi serviceDApi;

    @Autowired
    private RestTemplate restTemplate;

    @GetMapping("/greeting")
    public ResponseEntity<Map<String, Object>> greeting(
            @RequestParam(defaultValue = "world") String name,
            HttpServletRequest request) {

        String unit = request.getHeader(RoutingConstants.UNIT_KEY);
        String idc = request.getHeader(RoutingConstants.IDC_KEY);
        log.info("ServiceA HTTP: name={}, unit={}, idc={}", name, unit, idc);

        String serviceUnit = System.getenv("ROUTING_UNIT");
        if (unit != null && !unit.isEmpty() && serviceUnit != null && !serviceUnit.isEmpty()
                && !serviceUnit.equals(unit)) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", "Unit mismatch: request unit=[" + unit + "], service unit=[" + serviceUnit + "]");
            error.put("hostname", ServiceHelper.getHostname());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
        }

        java.util.Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String headerName = headerNames.nextElement();
            if (!headerName.toLowerCase().startsWith("x-")) {
                continue;
            }
            String headerValue = request.getHeader(headerName);
            if (headerValue != null) {
                RpcContext.getContext().setAttachment(headerName, headerValue);
            }
        }

        try {
            ServiceRequest req = ServiceRequest.newBuilder().setName(name).build();
            ServiceResponse bResponse = serviceBApi.process(req);

            Map<String, Object> result = new HashMap<>();
            result.put("message", bResponse.getMessage());
            result.put("fromService", "service-a -> " + bResponse.getFromService());
            result.put("trace", "A -> " + bResponse.getTrace());
            result.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> " + bResponse.getHostname());
            result.put("routingUnit", unit != null ? unit : "");
            result.put("routingIdc", idc != null ? idc : "");
            if (!bResponse.getUpstreamError().isEmpty()) {
                result.put("upstreamError", bResponse.getUpstreamError());
                result.put("errorType", bResponse.getErrorType());
            }
            return ResponseEntity.ok(result);
        } catch (RpcException e) {
            log.warn("ServiceA HTTP: Dubbo call to service-b failed", e);
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            error.put("errorType", ServiceHelper.classifyRpcError(e));
            error.put("failureDetail", ServiceHelper.getFailureDescription(e));
            error.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> service-b[DOWN]");
            HttpStatus status = e.getCode() == RpcException.FORBIDDEN_EXCEPTION
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_GATEWAY;
            return ResponseEntity.status(status).body(error);
        }
    }

    @GetMapping("/greeting-d")
    public ResponseEntity<Map<String, Object>> greetingD(
            @RequestParam(defaultValue = "world") String name,
            @RequestParam(defaultValue = "tri") String protocol,
            HttpServletRequest request) {

        String unit = request.getHeader(RoutingConstants.UNIT_KEY);
        String idc = request.getHeader(RoutingConstants.IDC_KEY);
        log.info("ServiceA.greetingD: name={}, protocol={}, unit={}, idc={}", name, protocol, unit, idc);

        String serviceUnit = System.getenv("ROUTING_UNIT");
        if (unit != null && !unit.isEmpty() && serviceUnit != null && !serviceUnit.isEmpty()
                && !serviceUnit.equals(unit)) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", "Unit mismatch: request unit=[" + unit + "], service unit=[" + serviceUnit + "]");
            error.put("hostname", ServiceHelper.getHostname());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error);
        }

        if ("http".equalsIgnoreCase(protocol)) {
            return callServiceDByHttp(name, request);
        } else {
            return callServiceDByTriple(name, request);
        }
    }

    private ResponseEntity<Map<String, Object>> callServiceDByTriple(
            String name, HttpServletRequest request) {

        java.util.Enumeration<String> headerNames = request.getHeaderNames();
        while (headerNames.hasMoreElements()) {
            String headerName = headerNames.nextElement();
            if (!headerName.toLowerCase().startsWith("x-")) {
                continue;
            }
            String headerValue = request.getHeader(headerName);
            if (headerValue != null) {
                RpcContext.getContext().setAttachment(headerName, headerValue);
            }
        }

        try {
            ServiceRequest req = ServiceRequest.newBuilder().setName(name).build();
            ServiceResponse dResponse = serviceDApi.process(req);

            Map<String, Object> result = new HashMap<>();
            result.put("message", dResponse.getMessage());
            result.put("fromService", "service-a -> " + dResponse.getFromService());
            result.put("trace", "A -> " + dResponse.getTrace());
            result.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> " + dResponse.getHostname());
            result.put("routingUnit", RpcContext.getContext().getAttachment(RoutingConstants.UNIT_KEY));
            result.put("routingIdc", RpcContext.getContext().getAttachment(RoutingConstants.IDC_KEY));
            result.put("protocol", "triple");
            if (!dResponse.getUpstreamError().isEmpty()) {
                result.put("upstreamError", dResponse.getUpstreamError());
                result.put("errorType", dResponse.getErrorType());
            }
            return ResponseEntity.ok(result);
        } catch (RpcException e) {
            log.warn("ServiceA greeting-d (triple): Dubbo call to service-d failed", e);
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            error.put("errorType", ServiceHelper.classifyRpcError(e));
            error.put("failureDetail", ServiceHelper.getFailureDescription(e));
            error.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> service-d[DOWN]");
            error.put("protocol", "triple");
            HttpStatus status = e.getCode() == RpcException.FORBIDDEN_EXCEPTION
                    ? HttpStatus.FORBIDDEN : HttpStatus.BAD_GATEWAY;
            return ResponseEntity.status(status).body(error);
        }
    }

    private ResponseEntity<Map<String, Object>> callServiceDByHttp(
            String name, HttpServletRequest request) {

        String unit = request.getHeader(RoutingConstants.UNIT_KEY);
        String idc = request.getHeader(RoutingConstants.IDC_KEY);

        try {
            String url = "http://service-d/api/process?name=" + name;

            HttpHeaders headers = new HttpHeaders();
            java.util.Enumeration<String> headerNames = request.getHeaderNames();
            while (headerNames.hasMoreElements()) {
                String headerName = headerNames.nextElement();
                if (!headerName.toLowerCase().startsWith("x-")) {
                    continue;
                }
                String headerValue = request.getHeader(headerName);
                if (headerValue != null) {
                    headers.set(headerName, headerValue);
                }
            }
            HttpEntity<Void> entity = new HttpEntity<>(headers);

            @SuppressWarnings("rawtypes")
            ResponseEntity<Map> response = restTemplate.exchange(
                    url, HttpMethod.GET, entity, Map.class);

            @SuppressWarnings("unchecked")
            Map<String, Object> body = response.getBody();
            if (body == null) {
                Map<String, Object> error = new HashMap<>();
                error.put("error", "Empty response from service-d");
                error.put("protocol", "http");
                return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(error);
            }

            Map<String, Object> result = new HashMap<>();
            result.put("message", body.getOrDefault("message", ""));
            result.put("fromService", "service-a -> " + body.getOrDefault("fromService", "service-d"));
            result.put("trace", "A -> " + body.getOrDefault("trace", "D"));
            result.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> "
                    + body.getOrDefault("hostname", ""));
            result.put("routingUnit", unit != null ? unit : "");
            result.put("routingIdc", idc != null ? idc : "");
            result.put("protocol", "http");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.warn("ServiceA greeting-d (http): HTTP call to service-d failed", e);
            Map<String, Object> error = new HashMap<>();
            error.put("error", "HTTP call to service-d failed: " + e.getMessage());
            error.put("errorType", "HTTP_ERROR");
            error.put("hostname", "service-a@" + ServiceHelper.getHostname() + " -> service-d[DOWN]");
            error.put("protocol", "http");
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(error);
        }
    }

    @GetMapping("/info")
    public ResponseEntity<Map<String, String>> info() {
        Map<String, String> info = new HashMap<>();
        info.put("service", "service-a");
        info.put("hostname", ServiceHelper.getHostname());
        info.put("unit", System.getenv().getOrDefault("ROUTING_UNIT", ""));
        info.put("idc", System.getenv().getOrDefault("ROUTING_IDC", ""));
        return ResponseEntity.ok(info);
    }
}

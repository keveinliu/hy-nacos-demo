package com.example.demo.servicea.controller;

import com.example.demo.common.routing.B3TraceContext;
import com.example.demo.common.routing.HttpHeaderPropagation;
import com.example.demo.common.routing.RoutingContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.client.ServiceInstance;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ServiceAController {

    private static final Logger log = LoggerFactory.getLogger(ServiceAController.class);

    private final DiscoveryClient discoveryClient;
    private final RestTemplate restTemplate;

    public ServiceAController(DiscoveryClient discoveryClient) {
        this.discoveryClient = discoveryClient;
        this.restTemplate = new RestTemplate(requestFactory());
    }

    @GetMapping("/greeting")
    public ResponseEntity<Map<String, Object>> greeting(
            @RequestParam(defaultValue = "world") String name,
            HttpServletRequest request) {

        String unit = request.getHeader(RoutingContext.UNIT_HEADER);
        String idc  = request.getHeader(RoutingContext.IDC_HEADER);

        log.info("ServiceA HTTP: name={}, unit={}, idc={}", name, unit, idc);

        B3TraceContext span = B3TraceContext.nextSpan(request::getHeader);
        log.info("ServiceA span: traceId={}, spanId={}, parentSpanId={}",
                span.getTraceId(), span.getSpanId(), span.getParentSpanId());

        Map<String, String> bResponse;
        try {
            bResponse = callServiceB(name, request, span);
        } catch (RestClientException | IllegalStateException e) {
            Map<String, Object> error = new HashMap<>();
            error.put("error", e.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(error);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("message", bResponse.get("message"));
        result.put("fromService", "service-a -> " + bResponse.get("fromService"));
        result.put("trace", "A -> " + bResponse.get("trace"));
        result.put("routingUnit", unit != null ? unit : "");
        result.put("routingIdc", idc != null ? idc : "");
        addSpanFields(result, span);
        copyIfPresent(result, "serviceBSpanId", bResponse, "b3SpanId");
        copyIfPresent(result, "serviceBParentSpanId", bResponse, "b3ParentSpanId");
        copyIfPresent(result, "serviceCSpanId", bResponse, "serviceCSpanId");
        copyIfPresent(result, "serviceCParentSpanId", bResponse, "serviceCParentSpanId");
        return ResponseEntity.ok(result);
    }

    @GetMapping("/info")
    public ResponseEntity<Map<String, String>> info() {
        Map<String, String> info = new HashMap<>();
        info.put("service", "service-a");
        info.put("unit", System.getenv().getOrDefault("ROUTING_UNIT", ""));
        info.put("idc",  System.getenv().getOrDefault("ROUTING_IDC", ""));
        return ResponseEntity.ok(info);
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> callServiceB(String name, HttpServletRequest request, B3TraceContext span) {
        ServiceInstance instance = firstInstance("service-b");
        String url = UriComponentsBuilder.fromHttpUrl(instance.getUri().toString())
                .path("/api/process")
                .queryParam("name", name)
                .toUriString();

        HttpHeaders headers = new HttpHeaders();
        HttpHeaderPropagation.writeRoutingHeaders(request::getHeader, headers::set);
        HttpHeaderPropagation.writeB3Headers(span, headers::set);

        ResponseEntity<Map> response = restTemplate.exchange(
                url, HttpMethod.GET, new HttpEntity<>(headers), Map.class);
        Map<String, String> body = (Map<String, String>) response.getBody();
        if (body == null) {
            throw new IllegalStateException("Empty response from service-b");
        }
        return body;
    }

    private ServiceInstance firstInstance(String serviceId) {
        List<ServiceInstance> instances = discoveryClient.getInstances(serviceId);
        if (instances == null || instances.isEmpty()) {
            throw new IllegalStateException("No HTTP instances found for " + serviceId);
        }
        String idc = System.getenv("ROUTING_IDC");
        String unit = System.getenv("ROUTING_UNIT");
        return instances.stream()
                .filter(this::isHttpInstance)
                .filter(instance -> metadataMatches(instance, "idc", idc))
                .findFirst()
                .orElseGet(() -> instances.stream()
                        .filter(this::isHttpInstance)
                        .filter(instance -> metadataMatches(instance, "unit", unit))
                        .findFirst()
                        .orElseGet(() -> instances.stream()
                                .filter(this::isHttpInstance)
                                .findFirst()
                                .orElse(instances.get(0))));
    }

    private void addSpanFields(Map<String, Object> result, B3TraceContext span) {
        result.put("b3TraceId", span.getTraceId());
        result.put("b3SpanId", span.getSpanId());
        result.put("b3ParentSpanId", span.getParentSpanId() != null ? span.getParentSpanId() : "");
    }

    private static SimpleClientHttpRequestFactory requestFactory() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(3000);
        requestFactory.setReadTimeout(5000);
        return requestFactory;
    }

    private boolean isHttpInstance(ServiceInstance instance) {
        return "http".equalsIgnoreCase(instance.getMetadata().getOrDefault("protocol", "http"));
    }

    private boolean metadataMatches(ServiceInstance instance, String key, String expected) {
        return expected != null && !expected.isEmpty() && expected.equals(instance.getMetadata().get(key));
    }

    private void copyIfPresent(Map<String, Object> result, String targetKey, Map<String, String> source, String sourceKey) {
        String value = source.get(sourceKey);
        if (value != null) {
            result.put(targetKey, value);
        }
    }
}

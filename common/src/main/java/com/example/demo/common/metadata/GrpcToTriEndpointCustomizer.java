package com.example.demo.common.metadata;

import org.apache.dubbo.registry.client.ServiceInstance;
import org.apache.dubbo.registry.client.ServiceInstanceCustomizer;
import org.apache.dubbo.rpc.model.ApplicationModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class GrpcToTriEndpointCustomizer implements ServiceInstanceCustomizer {

    private static final Logger log = LoggerFactory.getLogger(GrpcToTriEndpointCustomizer.class);

    private static final String ENDPOINTS_KEY = "dubbo.endpoints";

    @Override
    public void customize(ServiceInstance serviceInstance, ApplicationModel applicationModel) {
        Map<String, String> metadata = serviceInstance.getMetadata();
        String endpointsJson = metadata.get(ENDPOINTS_KEY);
        if (endpointsJson == null || endpointsJson.isEmpty()) {
            return;
        }

        List<EndpointEntry> entries = parseEndpoints(endpointsJson);
        if (entries.isEmpty()) {
            return;
        }

        boolean hasTri = entries.stream().anyMatch(e -> "tri".equals(e.protocol));
        boolean hasGrpc = entries.stream().anyMatch(e -> "grpc".equals(e.protocol));

        if (hasTri || !hasGrpc) {
            return; // tri already exists, or no grpc to convert
        }

        // Add tri entries for each grpc endpoint
        for (EndpointEntry entry : entries) {
            if ("grpc".equals(entry.protocol)) {
                entries.add(new EndpointEntry(entry.port, "tri"));
            }
        }

        String updated = formatEndpoints(entries);
        metadata.put(ENDPOINTS_KEY, updated);
        log.debug("Added tri endpoints from grpc: {} -> {}", endpointsJson, updated);
    }

    @Override
    public int getPriority() {
        return 200; // after EnvMetadataCustomizer (100)
    }

    static List<EndpointEntry> parseEndpoints(String json) {
        List<EndpointEntry> result = new ArrayList<>();
        String content = json.trim();
        if (content.startsWith("[") && content.endsWith("]")) {
            content = content.substring(1, content.length() - 1).trim();
            if (content.isEmpty()) {
                return result;
            }
            for (String part : content.split("\\},\\s*\\{")) {
                part = part.replace("{", "").replace("}", "").trim();
                String port = null;
                String protocol = null;
                for (String kv : part.split(",")) {
                    String[] pair = kv.split(":", 2);
                    if (pair.length == 2) {
                        String key = pair[0].trim().replace("\"", "");
                        String value = pair[1].trim().replace("\"", "");
                        if ("port".equals(key)) {
                            port = value;
                        } else if ("protocol".equals(key)) {
                            protocol = value;
                        }
                    }
                }
                if (port != null && protocol != null) {
                    result.add(new EndpointEntry(Integer.parseInt(port), protocol));
                }
            }
        }
        return result;
    }

    static String formatEndpoints(List<EndpointEntry> entries) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < entries.size(); i++) {
            if (i > 0) {
                sb.append(",");
            }
            sb.append("{\"port\":").append(entries.get(i).port)
              .append(",\"protocol\":\"").append(entries.get(i).protocol).append("\"}");
        }
        sb.append("]");
        return sb.toString();
    }

    static class EndpointEntry {
        final int port;
        final String protocol;

        EndpointEntry(int port, String protocol) {
            this.port = port;
            this.protocol = protocol;
        }
    }
}

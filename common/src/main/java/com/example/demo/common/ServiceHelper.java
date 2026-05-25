package com.example.demo.common;

import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Shared utility for hostname resolution and upstream error type classification.
 * Used by all services to build graceful error responses when upstream calls fail.
 */
public final class ServiceHelper {

    private static final Logger log = LoggerFactory.getLogger(ServiceHelper.class);
    private static volatile String cachedHostname;

    private ServiceHelper() {}

    /**
     * Resolve the hostname of THIS service instance.
     * Priority: HOSTNAME env var (Docker/K8s) → InetAddress.getLocalHost() → "unknown".
     */
    public static String getHostname() {
        if (cachedHostname != null) {
            return cachedHostname;
        }
        synchronized (ServiceHelper.class) {
            if (cachedHostname != null) {
                return cachedHostname;
            }
            // 1. Try HOSTNAME env var (set by Docker/K8s)
            String hostname = System.getenv("HOSTNAME");
            if (hostname != null && !hostname.isEmpty()) {
                cachedHostname = hostname;
                return cachedHostname;
            }
            // 2. Try InetAddress
            try {
                hostname = InetAddress.getLocalHost().getHostName();
                if (hostname != null && !hostname.isEmpty()) {
                    cachedHostname = hostname;
                    return cachedHostname;
                }
            } catch (UnknownHostException e) {
                log.debug("Unable to resolve local hostname via InetAddress", e);
            }
            // 3. Fallback
            cachedHostname = "unknown";
            return cachedHostname;
        }
    }

    /**
     * Map a Dubbo RpcException error code to a human-readable error type string.
     */
    public static String classifyRpcError(RpcException e) {
        if (e == null) {
            return "UNKNOWN";
        }
        int code = e.getCode();
        switch (code) {
            case RpcException.NETWORK_EXCEPTION:
                return classifyNetworkError(e);
            case RpcException.TIMEOUT_EXCEPTION:
                return "TIMEOUT";
            case RpcException.FORBIDDEN_EXCEPTION:
                return "FORBIDDEN";
            case RpcException.SERIALIZATION_EXCEPTION:
                return "SERIALIZATION_ERROR";
            case RpcException.BIZ_EXCEPTION:
                return "BUSINESS_ERROR";
            default:
                return "UNKNOWN";
        }
    }

    /**
     * Further classify NETWORK_EXCEPTION by inspecting the root cause.
     */
    private static String classifyNetworkError(RpcException e) {
        Throwable cause = e.getCause();
        if (cause == null) {
            // Check the message for clues
            String msg = e.getMessage() != null ? e.getMessage().toLowerCase() : "";
            if (msg.contains("connection refused") || msg.contains("refused")) {
                return "CONNECTION_REFUSED";
            }
            if (msg.contains("timeout") || msg.contains("timed out")) {
                return "CONNECTION_TIMEOUT";
            }
            return "NETWORK_ERROR";
        }
        // Walk the cause chain
        Throwable root = cause;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        String className = root.getClass().getName();
        String msg = root.getMessage() != null ? root.getMessage().toLowerCase() : "";

        if (className.contains("ConnectException") || msg.contains("connection refused")) {
            return "CONNECTION_REFUSED";
        }
        if (className.contains("SocketTimeoutException") || msg.contains("timeout")) {
            return "CONNECTION_TIMEOUT";
        }
        if (className.contains("UnknownHostException") || msg.contains("unknown host")) {
            return "DNS_RESOLUTION_FAILURE";
        }
        if (className.contains("NoRouteToHostException")) {
            return "NO_ROUTE_TO_HOST";
        }
        return "NETWORK_ERROR";
    }

    /**
     * Extract a concise failure description from an RpcException.
     */
    public static String getFailureDescription(RpcException e) {
        if (e == null) {
            return "Unknown upstream failure";
        }
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage() != null ? root.getMessage() : e.getClass().getSimpleName();
    }
}

package com.example.demo.common.filter;

import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.apache.dubbo.common.constants.CommonConstants.CONSUMER;

@Activate(group = CONSUMER)
public class HeaderPropagationConsumerFilter implements Filter {

    private static final Logger log = LoggerFactory.getLogger(HeaderPropagationConsumerFilter.class);

    private static final Set<String> DUBBO_INTERNAL_KEYS = Set.of(
        "path", "interface", "group", "version", "timeout", "token",
        "application", "dubbo", "release", "side", "pid", "generic",
        "timestamp", "input", "monitor", "remote.application",
        "async", "return", "loadbalance", "mock"
    );

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        String targetService = invoker.getInterface().getSimpleName();
        String targetMethod = invocation.getMethodName();

        Map<String, String> attachments = RpcContext.getServerContext().getAttachments();
        int count = 0;
        if (attachments != null) {
            for (Map.Entry<String, String> entry : attachments.entrySet()) {
                String key = entry.getKey();
                if (key != null && entry.getValue() != null) {
                    invocation.setAttachment(key, entry.getValue());
                    count++;
                }
            }
        }

        if (log.isInfoEnabled()) {
            log.info("Outbound Dubbo call to {}.{}: propagated {} headers {}",
                targetService, targetMethod, count, summarizeBusinessHeaders(attachments));
        }

        return invoker.invoke(invocation);
    }

    private static String summarizeBusinessHeaders(Map<String, String> attachments) {
        if (attachments == null || attachments.isEmpty()) {
            return "[]";
        }
        Map<String, String> business = new HashMap<>();
        for (Map.Entry<String, String> entry : attachments.entrySet()) {
            String key = entry.getKey();
            if (key != null && !key.startsWith("dubbo.") && !DUBBO_INTERNAL_KEYS.contains(key)) {
                business.put(key, entry.getValue());
            }
        }
        return business.toString();
    }
}

package com.example.demo.common.filter;

import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;

import java.util.Map;
import java.util.Set;

import static org.apache.dubbo.common.constants.CommonConstants.PROVIDER;

@Activate(group = PROVIDER)
public class HeaderPropagationProviderFilter implements Filter {

    private static final Set<String> INTERNAL_ATTACHMENT_KEYS = Set.of(
        "path", "interface", "group", "version", "timeout", "token",
        "application", "dubbo", "release", "side", "pid", "generic",
        "timestamp", "input", "monitor", "remote.application",
        "async", "return", "loadbalance", "mock"
    );

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Map<String, Object> attachments = invocation.getObjectAttachments();
        if (attachments != null) {
            for (Map.Entry<String, Object> entry : attachments.entrySet()) {
                String key = entry.getKey();
                if (key == null || key.startsWith("dubbo.") || INTERNAL_ATTACHMENT_KEYS.contains(key)) {
                    continue;
                }
                Object value = entry.getValue();
                if (value != null) {
                    RpcContext.getServerContext().setAttachment(key, value.toString());
                }
            }
        }

        return invoker.invoke(invocation);
    }
}

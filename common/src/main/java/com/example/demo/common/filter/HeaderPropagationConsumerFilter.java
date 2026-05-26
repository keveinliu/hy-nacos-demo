package com.example.demo.common.filter;

import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;

import java.util.Map;

import static org.apache.dubbo.common.constants.CommonConstants.CONSUMER;

@Activate(group = CONSUMER)
public class HeaderPropagationConsumerFilter implements Filter {

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
        Map<String, String> attachments = RpcContext.getServerContext().getAttachments();
        if (attachments != null) {
            for (Map.Entry<String, String> entry : attachments.entrySet()) {
                String key = entry.getKey();
                if (key != null && entry.getValue() != null) {
                    invocation.setAttachment(key, entry.getValue());
                }
            }
        }

        return invoker.invoke(invocation);
    }
}

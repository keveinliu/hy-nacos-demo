package com.example.demo.serviceb.dubbo;

import com.example.demo.common.ServiceHelper;
import com.example.demo.common.api.ServiceBApi;
import com.example.demo.common.api.ServiceCApi;
import com.example.demo.common.proto.ServiceRequest;
import com.example.demo.common.proto.ServiceResponse;
import com.example.demo.common.routing.RoutingConstants;
import org.apache.dubbo.config.annotation.DubboReference;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@DubboService
public class ServiceBDubboImpl implements ServiceBApi {

    private static final Logger log = LoggerFactory.getLogger(ServiceBDubboImpl.class);

    @DubboReference(check = false)
    private ServiceCApi serviceCApi;

    @Override
    public ServiceResponse process(ServiceRequest request) {
        String unit = RpcContext.getContext().getAttachment(RoutingConstants.UNIT_KEY);
        String idc = RpcContext.getContext().getAttachment(RoutingConstants.IDC_KEY);
        log.info("ServiceB.process: name={}, unit={}, idc={}", request.getName(), unit, idc);

        String hostname = ServiceHelper.getHostname();
        String hostnamePrefix = "service-b@" + hostname;

        ServiceResponse cResponse;
        try {
            cResponse = serviceCApi.process(request);
        } catch (RpcException e) {
            log.warn("ServiceB upstream call to service-c failed: {}", e.getMessage());
            return ServiceResponse.newBuilder()
                    .setMessage("[B received] -> UPSTREAM_FAILED: service-c")
                    .setFromService("service-b")
                    .setTrace("B -> [ERROR]")
                    .setHostname(hostnamePrefix + " -> service-c[DOWN]")
                    .setUpstreamError(ServiceHelper.getFailureDescription(e))
                    .setErrorType(ServiceHelper.classifyRpcError(e))
                    .build();
        }

        return ServiceResponse.newBuilder()
                .setMessage("[B received] -> " + cResponse.getMessage())
                .setFromService("service-b")
                .setTrace("B -> " + cResponse.getTrace())
                .setHostname(hostnamePrefix + " -> " + cResponse.getHostname())
                .setUpstreamError(cResponse.getUpstreamError())
                .setErrorType(cResponse.getErrorType())
                .build();
    }
}

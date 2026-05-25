package com.example.demo.servicea.dubbo;

import com.example.demo.common.ServiceHelper;
import com.example.demo.common.api.ServiceAApi;
import com.example.demo.common.api.ServiceBApi;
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
public class ServiceADubboImpl implements ServiceAApi {

    private static final Logger log = LoggerFactory.getLogger(ServiceADubboImpl.class);

    @DubboReference(check = false)
    private ServiceBApi serviceBApi;

    @Override
    public ServiceResponse greeting(ServiceRequest request) {
        String unit = RpcContext.getContext().getAttachment(RoutingConstants.UNIT_KEY);
        String idc = RpcContext.getContext().getAttachment(RoutingConstants.IDC_KEY);
        log.info("ServiceA.greeting(Dubbo): name={}, unit={}, idc={}", request.getName(), unit, idc);

        String hostname = ServiceHelper.getHostname();
        String hostnamePrefix = "service-a@" + hostname;

        ServiceResponse bResponse;
        try {
            bResponse = serviceBApi.process(request);
        } catch (RpcException e) {
            log.warn("ServiceA upstream call to service-b failed: {}", e.getMessage());
            return ServiceResponse.newBuilder()
                    .setMessage("UPSTREAM_FAILED: service-b")
                    .setFromService("service-a")
                    .setTrace("A -> [ERROR]")
                    .setHostname(hostnamePrefix + " -> service-b[DOWN]")
                    .setUpstreamError(ServiceHelper.getFailureDescription(e))
                    .setErrorType(ServiceHelper.classifyRpcError(e))
                    .build();
        }

        return ServiceResponse.newBuilder()
                .setMessage(bResponse.getMessage())
                .setFromService("service-a -> " + bResponse.getFromService())
                .setTrace("A -> " + bResponse.getTrace())
                .setHostname(hostnamePrefix + " -> " + bResponse.getHostname())
                .setUpstreamError(bResponse.getUpstreamError())
                .setErrorType(bResponse.getErrorType())
                .build();
    }
}

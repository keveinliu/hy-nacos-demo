package com.example.demo.serviced.dubbo;

import com.example.demo.common.ServiceHelper;
import com.example.demo.common.api.ServiceDApi;
import com.example.demo.common.proto.ServiceRequest;
import com.example.demo.common.proto.ServiceResponse;
import com.example.demo.common.routing.RoutingConstants;
import org.apache.dubbo.config.annotation.DubboService;
import org.apache.dubbo.rpc.RpcContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@DubboService
public class ServiceDDubboImpl implements ServiceDApi {

    private static final Logger log = LoggerFactory.getLogger(ServiceDDubboImpl.class);

    @Override
    public ServiceResponse process(ServiceRequest request) {
        String unit = RpcContext.getContext().getAttachment(RoutingConstants.UNIT_KEY);
        String idc = RpcContext.getContext().getAttachment(RoutingConstants.IDC_KEY);
        log.info("ServiceD.process(Triple): name={}, unit={}, idc={}", request.getName(), unit, idc);

        return ServiceResponse.newBuilder()
                .setMessage("Hello from Service D (triple), name=" + request.getName())
                .setFromService("service-d")
                .setTrace("D")
                .setHostname("service-d@" + ServiceHelper.getHostname())
                .build();
    }
}

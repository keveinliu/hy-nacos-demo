package com.example.demo.common.protocol;

import org.apache.dubbo.rpc.model.FrameworkModel;
import org.apache.dubbo.rpc.protocol.tri.TripleProtocol;

public class GrpcProtocol extends TripleProtocol {

    public GrpcProtocol(FrameworkModel frameworkModel) {
        super(frameworkModel);
    }
}

# HTTP → gRPC 转码简版说明

## 目标

把进入 Gateway 的 HTTP/JSON 请求转成 gRPC 请求，再转发给 `service-a` 的 gRPC 端口。

当前目标：

- 服务：`service-a`
- gRPC 方法：`/com.example.demo.common.api.ServiceAApi/greeting`
- 后端端口：`9091`

---

## 整体思路

链路如下：

```text
HTTP JSON 请求
  -> HTTPRoute 匹配 /api/grpc/greeting
  -> ExtensionRef Filter: GrpcJsonTranscoder
  -> JSON body 编码成 protobuf
  -> protobuf 再封装成 gRPC frame
  -> 改写请求头/路径为 gRPC 形式
  -> 通过 HTTP/2 转发到 service-a:9091
  -> 返回时把 gRPC 响应解码回 JSON
```

这里真正跟目标服务强相关的只有三项：

1. `methodPath`
2. `requestSchema`
3. `responseSchema`

---

## 配置项说明

### 1. methodPath

来自 proto 的：

- `package`
- `service`
- `rpc method`

`service.proto` 中：

```proto
package com.example.demo.common.api;

service ServiceAApi {
  rpc greeting(ServiceRequest) returns (ServiceResponse);
}
```

所以：

```yaml
methodPath: /com.example.demo.common.api.ServiceAApi/greeting
```

---

### 2. requestSchema

来自请求消息：

```proto
message ServiceRequest {
  string name = 1;
}
```

所以：

```yaml
requestSchema:
  - name: name
    field: 1
    type: string
```

说明：

- `name`：HTTP JSON 里的字段名
- `field`：proto 里的字段号
- `type`：proto 字段类型

---

### 3. responseSchema

来自响应消息：

```proto
message ServiceResponse {
  string message = 1;
  string from_service = 2;
  string trace = 3;
  string hostname = 4;
  string upstream_error = 5;
  string error_type = 6;
}
```

所以：

```yaml
responseSchema:
  - name: message
    field: 1
    type: string
  - name: from_service
    field: 2
    type: string
  - name: trace
    field: 3
    type: string
  - name: hostname
    field: 4
    type: string
  - name: upstream_error
    field: 5
    type: string
  - name: error_type
    field: 6
    type: string
```

---

## 当前资源关系

### FilterDefinition

定义 JS 转码逻辑：

- 文件：`k8s/filterdefinition-grpc-json-transcoder.yaml`

### FilterConfig

定义 service-a 的 gRPC 方法和字段映射：

- 文件：`k8s/filterconfig-service-a.yaml`

### Filter

把 FilterDefinition 和 FilterConfig 绑定起来：

- 文件：`k8s/filter-service-a.yaml`

### HTTPRoute

把 `/api/grpc/greeting` 请求路由到 `service-a:9091`，并挂上转码 Filter：

- 文件：`k8s/gateway-httproute-grpc-transcode.yaml`

---

## 部署步骤

```bash
kubectl apply -f ~/Codebase/hy-nacos-demo/k8s/filterdefinition-grpc-json-transcoder.yaml
kubectl apply -f ~/Codebase/hy-nacos-demo/k8s/filterconfig-service-a.yaml
kubectl apply -f ~/Codebase/hy-nacos-demo/k8s/filter-service-a.yaml
kubectl apply -f ~/Codebase/hy-nacos-demo/k8s/gateway-httproute-grpc-transcode.yaml
```

如果只是更新 FilterDefinition：

```bash
kubectl apply -f ~/Codebase/hy-nacos-demo/k8s/filterdefinition-grpc-json-transcoder.yaml
kubectl annotate httproute -n derive-local service-a-grpc-transcode reconcile=$(date +%s) --overwrite
```

---

## 关键前提

### service-a 的 gRPC 端口必须走 HTTP/2

Service 需要声明：

```yaml
ports:
  - name: grpc9091
    port: 9091
    targetPort: 9091
    appProtocol: grpc
```

FSM gateway 侧已经做了 `grpc -> h2c` 归一化，因此会按 HTTP/2 连接后端。

---

## 当前实现状态

目前实验仍在调试中，已确认：

- HTTPRoute 已经能正确匹配到 `service-a:9091`
- Gateway 已经能加载 `GrpcJsonTranscoder` 过滤器
- FilterConfig / Filter / FilterDefinition 链路已经通了

仍需继续验证的点：

- 请求改写后的 gRPC 数据流是否被后端正确消费
- 返回值能否从 gRPC 响应正确解码成 JSON

---

## 最小配置示例

```yaml
methodPath: /com.example.demo.common.api.ServiceAApi/greeting
requestSchema:
  - name: name
    field: 1
    type: string
responseSchema:
  - name: message
    field: 1
    type: string
  - name: from_service
    field: 2
    type: string
  - name: trace
    field: 3
    type: string
  - name: hostname
    field: 4
    type: string
  - name: upstream_error
    field: 5
    type: string
  - name: error_type
    field: 6
    type: string
```

---

## 一句话总结

这个方案的核心就是：

**把 HTTP JSON body 按 proto 字段号编码成 protobuf，再按 gRPC 协议封装并转发到 service-a 的 gRPC 端口。**

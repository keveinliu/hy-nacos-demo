# HTTP -> gRPC 转码说明

## 概述

本文说明 `hy-nacos-demo` 中 `service-a` 的 HTTP -> gRPC 转码实验，重点包括：

- protobuf 编码和 gRPC 帧封装的原理
- 哪些内容与目标 gRPC 服务相关
- `methodPath`、`requestSchema`、`responseSchema` 应该如何配置
- 当前基于 FSM Gateway + Pipy JS 的实现现状与已知限制

当前目标服务：

- proto 文件：`common/src/main/proto/service.proto`
- gRPC 服务：`com.example.demo.common.api.ServiceAApi`
- gRPC 方法：`greeting`
- HTTP 入口路径（示例）：`/api/grpc/greeting`
- 后端端口：`9091`（集群里暴露的 gRPC/Triple 端口）

---

## 整体链路

```text
HTTP JSON 请求
  POST /api/grpc/greeting
  Content-Type: application/json
  Body: {"name":"test"}
           |
           v
GrpcJsonTranscoder 过滤器
  1. 解析 JSON body
  2. JSON -> protobuf 二进制
  3. protobuf -> gRPC frame
  4. 改写 HTTP 请求头与 path
  5. 通过 HTTP/2 转发到 gRPC 后端
           |
           v
service-a gRPC handler
  /com.example.demo.common.api.ServiceAApi/greeting
```

---

## 一、哪些内容依赖目标服务

真正跟目标服务强相关的只有 3 项：

1. `methodPath`
2. `requestSchema`
3. `responseSchema`

### 1. `methodPath`

它来自 proto 的：

- `package`
- `service`
- `rpc method`

proto：

```proto
package com.example.demo.common.api;

service ServiceAApi {
  rpc greeting(ServiceRequest) returns (ServiceResponse);
}
```

所以 gRPC 方法路径是：

```text
/com.example.demo.common.api.ServiceAApi/greeting
```

### 2. `requestSchema`

它来自请求消息定义：

```proto
message ServiceRequest {
  string name = 1;
}
```

因此配置是：

```yaml
requestSchema:
  - name: name
    field: 1
    type: string
```

### 3. `responseSchema`

它来自响应消息定义：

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

因此配置是：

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

## 二、protobuf 编码原理

以 `ServiceRequest { name = "test" }` 为例。

### 1. tag 编码

protobuf 每个字段前面都有一个 tag：

```text
tag = (field_number << 3) | wire_type
```

常见 wire type：

| wire type | 值 | 适用类型 |
|-----------|----|---------|
| VARINT | 0 | int32, int64, bool, enum |
| LENGTH_DELIMITED | 2 | string, bytes, 子消息 |

这里 `string name = 1`：

- field number = 1
- wire type = 2

所以：

```text
(1 << 3) | 2 = 10 = 0x0A
```

### 2. value 编码

字符串 `test` 的字节是：

```text
74 65 73 74
```

长度是 4，因此 payload 是：

```text
0A 04 74 65 73 74
```

含义：

- `0A`：字段 1，类型 string
- `04`：后续字符串长度为 4
- `74 65 73 74`：`test`

---

## 三、gRPC 帧封装

gRPC 传输的不是裸 protobuf，而是：

```text
+---------+----------------------+-------------------+
| byte 0  | bytes 1-4            | bytes 5+          |
| flags   | message length (BE)  | protobuf payload  |
+---------+----------------------+-------------------+
```

说明：

- byte 0：压缩标志（0 = 未压缩）
- bytes 1-4：消息长度，4 字节大端序
- bytes 5+：protobuf payload

如果 protobuf payload 是 6 字节：

```text
flags  = 00
length = 00 00 00 06
body   = 0A 04 74 65 73 74
```

最终 gRPC frame：

```text
00 00 00 00 06 0A 04 74 65 73 74
```

### 重点

gRPC frame 是协议层标准，**不依赖具体服务**。

服务只影响：

- `methodPath`
- request schema
- response schema

---

## 四、FilterConfig 字段说明

### 1. `methodPath`

指定调用哪个 gRPC 方法：

```yaml
methodPath: /com.example.demo.common.api.ServiceAApi/greeting
```

### 2. `requestSchema`

把 HTTP JSON 字段映射到 protobuf 字段：

```yaml
requestSchema:
  - name: name
    field: 1
    type: string
```

字段含义：

- `name`：JSON key 名称
- `field`：proto 字段号
- `type`：proto 类型

### 3. `responseSchema`

把 protobuf 响应字段映射回 JSON：

```yaml
responseSchema:
  - name: message
    field: 1
    type: string
  - name: from_service
    field: 2
    type: string
```

---

## 五、service-a 的完整 FilterConfig 示例

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: FilterConfig
metadata:
  name: grpc-transcode-service-a
  namespace: derive-local
spec:
  config: |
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

## 六、给其他服务复用

这套 JS 逻辑本身是通用的，换服务只需要改配置。

### service-b

```yaml
methodPath: /com.example.demo.common.api.ServiceBApi/process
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

### service-c

```yaml
methodPath: /com.example.demo.common.api.ServiceCApi/process
```

### service-d

```yaml
methodPath: /com.example.demo.common.api.ServiceDApi/process
```

---

## 七、Pipy JS 语法约束（实测）

在 Gateway Filter 场景里，Pipy JS 语法子集比标准 JavaScript 更严格。

### 1. 顶层结构要求

最安全的写法：

```javascript
export default function (config, resources) {
  function helper() {
    // ...
  }

  return pipeline($=>$
    .pipeNext()
  )
}
```

### 2. 已验证可用的语法

- `export default function (...) { ... }`
- `if / else`
- `switch / case`
- `for (var i = 0; i < n; i++)`
- `array.forEach(...)`
- helper 函数放在 `export default function` 内部
- 箭头函数（项目已有脚本中大量使用）

### 3. 已验证高风险或报错的写法

避免：

- `while (...) { ... }`
- `do { ... } while (...)`
- `for (;;) { ... }`
- `continue`
- 顶层 IIFE，例如 `((function(){ ... })())`
- `export default` 之前定义顶层 `var` / `function`

### 4. 实践建议

如果不确定，尽量模仿这些现有 Gateway Filter：

- `RequestHeaderModifier.js`
- `URLRewrite.js`
- `CircuitBreak.js`

---

## 八、当前实现状态与限制

当前 `GrpcJsonTranscoder` 仍然处于实验阶段，已经确认的点：

1. Gateway 能正确加载该 filter，且 HTTPRoute 能正确命中到 `service-a:9091`
2. `methodPath`、`requestSchema`、`responseSchema` 能被正确注入到 filter
3. 服务端若收到不正确的 gRPC body/frame，会一直等待或直接返回协议错误

### 当前调试中发现的关键问题

1. **不仅要改 body，还要保证整个请求消息被正确重建**
   - 包括 headers、path、body
   - 只改 body 容易造成上下游状态不一致

2. **改写 body 之后，`content-length` 必须同步处理**
   - 如果保留原始 JSON 的长度，后端会等待更多数据，表现为 hang
   - 更安全的方式是：删除 `content-length`，让编码后的请求重新计算长度或由协议层处理

3. **gRPC 请求除了 body 之外，还必须具备：**
   - `content-type: application/grpc`
   - `te: trailers`
   - 正确的 `:path`
   - HTTP/2 传输（`appProtocol: h2c` 或 gateway 内部归一化结果）

4. **响应解码是单独的问题**
   - gRPC 返回的是 frame + protobuf，不是 JSON
   - 如果要返回给 HTTP 客户端，需要显式做：
     - gRPC frame -> protobuf bytes
     - protobuf bytes -> JSON

5. **当前最安全的实现方式**
   - 使用 `decodeHTTPRequest()` / `replaceMessage()` / `encodeHTTPRequest()` 完整重建请求
   - 再使用 `decodeHTTPResponse()` / `replaceMessage()` / `encodeHTTPResponse()` 完整重建响应

---

## 九、最小编码验证

对 `service-a`，最关键的字节序列应该是：

```text
输入 JSON:
  {"name":"test"}

protobuf payload:
  0A 04 74 65 73 74

gRPC frame:
  00 00 00 00 06 0A 04 74 65 73 74
```

如果请求体不是这组字节，`service-a` 就无法正确解码。

---

## 十、新增 gRPC 服务 checklist

假设有一个新的 proto：

```proto
message OrderRequest {
  string orderId = 1;
  int32 amount = 2;
}

message OrderResponse {
  string status = 1;
  string message = 2;
}

service OrderApi {
  rpc createOrder(OrderRequest) returns (OrderResponse);
}
```

你需要推导出：

### 1. methodPath

```yaml
methodPath: /com.example.order.OrderApi/createOrder
```

### 2. requestSchema

```yaml
requestSchema:
  - name: orderId
    field: 1
    type: string
  - name: amount
    field: 2
    type: int32
```

### 3. responseSchema

```yaml
responseSchema:
  - name: status
    field: 1
    type: string
  - name: message
    field: 2
    type: string
```

### 4. 严格要求

`field` 必须和 `.proto` 中的字段号完全一致。

如果字段号写错，可能出现：

- 后端读到空值 / 默认值
- 值被映射到错误字段
- 后端直接拒绝或无法解析消息

---

## 十一、总结

真正跟服务相关的只有 3 项：

1. `methodPath`
2. `requestSchema`
3. `responseSchema`

其他都是通用协议处理逻辑：

- protobuf wire encoding
- gRPC frame wrapping
- HTTP/2 请求格式
- gateway filter 管线处理

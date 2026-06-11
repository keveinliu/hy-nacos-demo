# FSM CRD 使用总结

本会话覆盖了 FSM (Flomesh Service Mesh) 中关键 CRD 及其用法，涵盖 Gateway API 模式与 Sidecar Mesh 模式下的负载均衡、熔断、限流、请求终止等场景。

---

## 1. BackendLBPolicy — 后端负载均衡策略 (Gateway API)

**用途**：为 Gateway API 模式下的后端 Service 配置负载均衡算法和会话保持。

### 基本信息

| 属性 | 值 |
|---|---|
| API Group | `gateway.flomesh.io` |
| Version | `v1alpha2` |
| Short Name | `blbpolicy` |
| Scope | Namespaced |
| Policy 类型 | Direct（直接附加到后端） |

### Spec 字段

| 字段 | 必填 | 说明 |
|---|---|---|
| `targetRefs` | 是 | 目标后端引用，支持 `Service`（group: `""`）和 `ServiceImport`（group: `flomesh.io`），1-16 个 |
| `algorithm` | 否 | `RoundRobin`（默认）/ `LeastLoad` |
| `sessionPersistence` | 否 | 会话保持配置 |
| `sessionPersistence.type` | — | `Cookie`（默认）/ `Header` |
| `sessionPersistence.sessionName` | — | 会话 token 名称，最多 128 字符 |
| `sessionPersistence.absoluteTimeout` | — | 会话绝对超时，如 `1h30m` |
| `sessionPersistence.idleTimeout` | — | 会话空闲超时，如 `15m` |
| `sessionPersistence.cookieConfig.lifetimeType` | — | `Session`（默认）/ `Permanent`。Permanent 时必须指定 `absoluteTimeout` |

### 示例

```yaml
apiVersion: gateway.flomesh.io/v1alpha2
kind: BackendLBPolicy
metadata:
  name: backend-lb-example
  namespace: default
spec:
  targetRefs:
    - group: ""
      kind: Service
      name: my-service
  algorithm: LeastLoad
  sessionPersistence:
    type: Cookie
    sessionName: fsm-session
    absoluteTimeout: 1h
    idleTimeout: 15m
    cookieConfig:
      lifetimeType: Session
```

最简版本（仅轮询）：

```yaml
apiVersion: gateway.flomesh.io/v1alpha2
kind: BackendLBPolicy
metadata:
  name: simple-round-robin
  namespace: default
spec:
  targetRefs:
    - group: ""
      kind: Service
      name: my-service
  algorithm: RoundRobin
```

### 注意事项

- 如果 HTTPRoute/GRPCRoute 的 rule 级别也定义了 `sessionPersistence`，**route rule 优先**，会覆盖 BackendLBPolicy 的设置
- 如果 `sessionPersistence` 和 `algorithm` 都未设置，策略被视为空，不会被应用
- 运行时由 Pipy 脚本 `backend.js` 和 `balancer-http.js` 执行

---

## 2. CircuitBreaker — 熔断器 (Gateway API Filter 扩展)

**用途**：作为 Gateway API 的 Filter Extension，由 HTTPRoute/GRPCRoute 的 `filters` 字段引用，在网关出站流量中执行熔断。

### 基本信息

| 属性 | 值 |
|---|---|
| API Group | `extension.gateway.flomesh.io` |
| Version | `v1alpha1` |
| Label | `gateway.flomesh.io/extension: Filter` |
| Scope | Namespaced |

### Spec 字段

| 字段 | 默认值 | 说明 |
|---|---|---|
| `latencyThreshold` | `1s` | 慢请求判定阈值 |
| `errorCountThreshold` | `10` | 错误请求绝对数量阈值 |
| `errorRatioThreshold` | `0.5` | 错误请求比例阈值（0.00~1.00） |
| `concurrencyThreshold` | `0` | 并发请求阈值 |
| `checkInterval` | `5s` | 健康检查间隔 |
| `breakInterval` | `30s` | 熔断持续时长 |
| `response.status` | `429` | 熔断响应 HTTP 状态码 |
| `response.body` | `"Circuit breaker triggered"` | 熔断响应体 |
| `response.headers` | — | 自定义响应头 |

### 熔断触发条件

**所有条件必须同时满足** （出自 `CircuitBreak.js` 实际逻辑）：

```
统计窗口内 → 总请求数 > 0
        且 并发数 >= concurrencyThreshold
        且 错误数 >= errorCountThreshold
        且 错误率 >= errorRatioThreshold
```

触发后 `breakInterval` 内所有请求直接拒绝，返回配置的 `response`。

### 示例

**步骤 1** — 创建 CircuitBreaker：

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: CircuitBreaker
metadata:
  name: backend-cb
  namespace: default
spec:
  latencyThreshold: 2s
  errorCountThreshold: 5
  errorRatioThreshold: 0.3
  concurrencyThreshold: 100
  checkInterval: 10s
  breakInterval: 60s
  response:
    status: 503
    body: "Service temporarily unavailable, please retry later"
```

**步骤 2** — 在 HTTPRoute 中引用：

```yaml
apiVersion: gateway.networking.k8s.io/v1
kind: HTTPRoute
metadata:
  name: my-route
  namespace: default
spec:
  parentRefs:
    - name: my-gateway
  rules:
    - matches:
        - path:
            type: PathPrefix
            value: /api
      filters:
        - type: ExtensionRef
          extensionRef:
            group: extension.gateway.flomesh.io
            kind: CircuitBreaker
            name: backend-cb
      backendRefs:
        - name: my-service
          port: 80
```

### 运行时

- 熔断作用于**出站**流量（Gateway outbound HTTP 插件链 priority 120）
- `latencyThreshold`：请求耗时 >= 该值即计入错误计数
- 统计窗口在 `checkInterval` 到期时重置

---

## 3. UpstreamTrafficSetting — Sidecar 模式熔断配置

**用途**：Sidecar Mesh 模式下的上游流量管理，包括连接池、熔断、限流等。**不是独立的熔断 CRD**，熔断配置内嵌在 `connectionSettings.http.circuitBreaking` 中。

### 基本信息

| 属性 | 值 |
|---|---|
| API Group | `policy.flomesh.io` |
| Version | `v1alpha1` |
| Short Name | `upstreamtrafficsetting` |
| Scope | Namespaced |
| 关联方式 | `spec.host` 指定上游服务 FQDN 或服务名 |

### `circuitBreaking` 字段

| 字段 | 默认值 | 说明 |
|---|---|---|
| `statTimeWindow` | `30s` | 统计时间窗口 |
| `minRequestAmount` | `100` | 窗口内触发熔断所需的最小请求数 |
| `slowTimeThreshold` | `5s` | 慢请求耗时阈值 |
| `slowAmountThreshold` | `0` | 慢请求绝对数量阈值 |
| `slowRatioThreshold` | `0.0` | 慢请求比例阈值 |
| `errorAmountThreshold` | `0` | 错误请求（status > 499）绝对数量阈值 |
| `errorRatioThreshold` | `0.0` | 错误请求比例阈值 |
| `degradedTimeWindow` | `30s` | 熔断恢复时间窗 |
| `degradedStatusCode` | `409` | 熔断响应 HTTP 状态码 |
| `degradedResponseContent` | `"Coming soon ..."` | 熔断响应体 |

### 完整示例

```yaml
apiVersion: policy.flomesh.io/v1alpha1
kind: UpstreamTrafficSetting
metadata:
  name: my-upstream-settings
  namespace: default
spec:
  host: "my-service.default.svc.cluster.local"
  connectionSettings:
    tcp:
      maxConnections: 1024
      connectTimeout: 5s
    http:
      maxRequests: 1024
      maxRequestsPerConnection: 100
      maxPendingRequests: 512
      circuitBreaking:
        statTimeWindow: 30s
        minRequestAmount: 50
        slowTimeThreshold: 3s
        slowAmountThreshold: 10
        slowRatioThreshold: 0.5
        errorAmountThreshold: 20
        errorRatioThreshold: 0.3
        degradedTimeWindow: 60s
        degradedStatusCode: 503
        degradedResponseContent: "Circuit breaker open, please retry later"
```

### 与 Gateway CircuitBreaker 的核心差异

| 维度 | Sidecar (`UpstreamTrafficSetting`) | Gateway (`CircuitBreaker`) |
|---|---|---|
| 关联方式 | `spec.host` 指定上游 | HTTPRoute filter `extensionRef` 引用 |
| 慢请求 | **独立**慢请求阈值（amount + ratio） | 仅 `latencyThreshold`，计入同一错误计数 |
| 熔断条件 | 慢/错误**分别判断**，任一触发 | 多条件**同时满足**才触发 |
| 并发阈值 | ❌ 无 | `concurrencyThreshold` |
| 最小请求数 | ✅ `minRequestAmount` | ❌ 无 |

Sidecar 侧的熔断更关注**慢请求与错误分离检测**，Gateway 侧则是**多维度联合判定**。

---

## 4. RequestTermination — 请求终止 (Gateway API Filter)

**用途**：无条件终止匹配的请求，返回自定义响应。典型场景：封禁路径、维护模式、黑名单。

### 基本信息

| 属性 | 值 |
|---|---|
| API Group | `extension.gateway.flomesh.io` |
| Version | `v1alpha1` |
| Label | `gateway.flomesh.io/extension: Filter` |
| Scope | Namespaced |

### Spec 字段

| 字段 | 默认值 | 说明 |
|---|---|---|
| `response.status` | `500` | HTTP 状态码（0~600） |
| `response.headers` | — | 自定义响应头 |
| `response.body` | `"Request termination triggered"` | 响应体内容 |

### 示例

**步骤 1** — 创建 RequestTermination：

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: RequestTermination
metadata:
  name: block-admin
  namespace: default
spec:
  response:
    status: 403
    body: "This endpoint has been disabled"
    headers:
      X-Blocked-Reason: "admin maintenance"
```

**步骤 2** — 在 HTTPRoute filter 中引用：

```yaml
apiVersion: gateway.networking.k8s.io/v1
kind: HTTPRoute
metadata:
  name: my-route
  namespace: default
spec:
  parentRefs:
    - name: my-gateway
  rules:
    - matches:
        - path:
            type: PathPrefix
            value: /api
      backendRefs:
        - name: my-service
          port: 80
    - matches:
        - path:
            type: PathPrefix
            value: /admin
      filters:
        - type: ExtensionRef
          extensionRef:
            group: extension.gateway.flomesh.io
            kind: RequestTermination
            name: block-admin
```

### 与 CircuitBreaker 对比

| 维度 | RequestTermination | CircuitBreaker |
|---|---|---|
| 触发方式 | **无条件**，匹配规则即终止 | **条件触发**（错误/延迟超阈值） |
| 配置复杂度 | 仅 `response` 三个字段 | 7 个阈值 + 响应配置 |
| 典型场景 | 封禁路径、维护模式 | 保护后端防雪崩 |
| 恢复方式 | 删除/修改 Route filter | 自动恢复（breakInterval 到期） |

---

## 5. Sidecar 模式 — 请求终止替代方案

Sidecar 模式**没有**独立的 RequestTermination CRD，可通过以下两种方式实现类似效果：

### 5.1 `AccessControl` — 访问阻断（简单拒绝）

拒绝特定来源到后端的流量，但不能自定义响应码和响应体。

```yaml
apiVersion: policy.flomesh.io/v1alpha1
kind: AccessControl
metadata:
  name: block-ip-range
  namespace: default
spec:
  backends:
    - name: my-service
      port:
        number: 80
  sources:
    - kind: IPRange
      name: 10.0.0.0/8
```

效果：`10.0.0.0/8` 网段无法访问 `my-service`，但返回的是连接拒绝/无路由。

### 5.2 `PluginConfig` — 注入自定义终止插件（完全等效）

通过自定义 Pipy JS 脚本实现与 Gateway `RequestTermination` 相同的效果。

```yaml
apiVersion: plugin.flomesh.io/v1alpha1
kind: PluginConfig
metadata:
  name: request-terminator
  namespace: default
spec:
  plugin: request-termination
  destinationRefs:
    - kind: Service
      name: my-service
      namespace: default
  config:
    response:
      status: 403
      body: "This endpoint has been disabled"
```

对应插件 JS（与 Gateway 的 `RequestTermination.js` 逻辑一致）：

```js
((config) => pipy()
  .pipeline()
  .replaceData()
  .replaceMessage(
    new Message(
      { status: config.response?.status || 503 },
      config.response?.body || 'Service unavailable'
    )
  )
)(config)
```

---

## 6. Sidecar 模式 — 限流配置（UpstreamTrafficSetting）

限流内嵌在 `UpstreamTrafficSetting` 中，基于 token bucket 算法，分三个层级。

### 架构

```
UpstreamTrafficSetting
├── spec.rateLimit                    ← 服务级限流
│   ├── local.tcp                     ← TCP 连接级
│   └── local.http                    ← HTTP 请求级
└── spec.httpRoutes[].rateLimit       ← 路由级限流（按 path）
    └── local                         ← HTTP 请求级
```

### 6.1 服务级限流

```yaml
apiVersion: policy.flomesh.io/v1alpha1
kind: UpstreamTrafficSetting
metadata:
  name: rate-limit-global
  namespace: default
spec:
  host: "my-service.default.svc.cluster.local"
  rateLimit:
    local:
      tcp:
        connections: 100      # 每秒 100 个 TCP 连接
        unit: second
        burst: 20
      http:
        requests: 1000        # 每分钟 1000 个 HTTP 请求
        unit: minute
        burst: 50
        responseStatusCode: 429
        responseHeadersToAdd:
          - name: Retry-After
            value: "60"
```

### 6.2 路由级限流

按请求路径做差异化限流，优先级高于服务级：

```yaml
apiVersion: policy.flomesh.io/v1alpha1
kind: UpstreamTrafficSetting
metadata:
  name: per-route-rl
  namespace: default
spec:
  host: "my-service.default.svc.cluster.local"
  rateLimit:
    local:
      http:
        requests: 200
        unit: second
  httpRoutes:
    - path: /api/vip
      rateLimit:
        local:
          requests: 5000
          unit: minute
    - path: /api/public
      rateLimit:
        local:
          requests: 100
          unit: minute
          responseStatusCode: 429
          responseHeadersToAdd:
            - name: Retry-After
              value: "60"
```

### 6.3 限流字段速查

| 层级 | 字段 | 说明 |
|---|---|---|
| **TCP** | `connections` | 单位时间内允许的连接数 |
| | `unit` | 时间单位：`second` / `minute` / `hour` |
| | `burst` | 突发额外连接数 |
| **HTTP** | `requests` | 单位时间内允许的请求数 |
| | `unit` | 同上 |
| | `burst` | 突发额外请求数 |
| | `responseStatusCode` | 限流响应码（默认 429） |
| | `responseHeadersToAdd` | 限流响应附加头 |

### 6.4 运行时插件链

| 插件 | 链路 | 作用 |
|---|---|---|
| `inbound-throttle-service.js` | inbound-http (pri 130) | 入站服务级 HTTP 限流 |
| `inbound-throttle-route.js` | inbound-http (pri 120) | 入站路由级 HTTP 限流 |
| `outbound-throttle-service.js` | outbound-http (pri 110) | 出站服务级 HTTP 限流 |
| `outbound-throttle-route.js` | outbound-http (pri 100) | 出站路由级 HTTP 限流 |

---

## 快速对照

| 场景 | 使用哪个 CRD | 怎么配 |
|---|---|---|
| Gateway — 负载均衡 | `BackendLBPolicy` | `targetRefs` 指向 Service |
| Gateway — 熔断 | `CircuitBreaker` + HTTPRoute filter `extensionRef` | 两步：先建 CB，再在 Route 中引用 |
| Gateway — 请求终止 | `RequestTermination` + HTTPRoute filter `extensionRef` | 两步：先建 CR，再在 Route filter 中引用 |
| Sidecar — 连接池 | `UpstreamTrafficSetting` | `connectionSettings.tcp/http` |
| Sidecar — 熔断 | `UpstreamTrafficSetting` | `connectionSettings.http.circuitBreaking` |
| Sidecar — 限流 | `UpstreamTrafficSetting` | `rateLimit`（服务级） + `httpRoutes[].rateLimit`（路由级） |
| Sidecar — 请求阻断 | `AccessControl`（简单拒绝）或 `PluginConfig`（自定义响应） | 分别配置 sources/backends 或注入自定义 JS 插件 |

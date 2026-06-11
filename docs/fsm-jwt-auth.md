# FSM Gateway JWT 认证插件

## 概述

`JwtAuth` 是 FSM Gateway 的 HTTP 路由级 JWT Bearer Token 认证插件。通过 Filter CRD 挂载到 HTTPRoute 规则上，对匹配的请求强制执行 JWT 验证。

## 架构

插件由三个 Kubernetes CRD 组成：

```
HTTPRoute ──(extensionRef)──▶ Filter ──(definitionRef)──▶ FilterDefinition (Pipy JS 脚本)
                               Filter ──(configRef)──────▶ FilterConfig (JWT 参数)
```

| CRD | 作用 | 范围 |
|-----|------|------|
| `FilterDefinition` | 定义 JWT 校验逻辑（内联 Pipy JS） | Cluster |
| `FilterConfig` | 提供校验参数（issuer、audience 等） | Namespaced |
| `Filter` | 将 Definition + Config 绑定，挂载到路由 | Namespaced |

## 部署

### 1. 创建 FilterDefinition

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: FilterDefinition
metadata:
  name: fsm-jwt-auth
spec:
  scope: Route
  protocol: http
  type: JwtAuth
  script: |
    export default function (config) {
      # ... Pipy JS 脚本（见下文）
    }
```

### 2. 创建 FilterConfig

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: FilterConfig
metadata:
  name: fsm-jwt-auth-config
  namespace: default
spec:
  config: |
    tokenHeader: "authorization"
    tokenScheme: "Bearer"
    issuer: "https://auth.example.com"
    audience: ""
    requireExp: true
    clockSkewSeconds: 0
    denyStatusCode: 401
    denyBody: "Unauthorized"
    forwardClaims: true
    forwardClaimPrefix: "X-Auth-"
```

### 3. 创建 Filter（绑定并挂载到路由）

```yaml
apiVersion: extension.gateway.flomesh.io/v1alpha1
kind: Filter
metadata:
  name: fsm-jwt-auth-filter
  namespace: default
spec:
  type: JwtAuth
  definitionRef:
    group: extension.gateway.flomesh.io
    kind: FilterDefinition
    name: fsm-jwt-auth
  configRef:
    group: extension.gateway.flomesh.io
    kind: FilterConfig
    name: fsm-jwt-auth-config
```

### 4. 在 HTTPRoute 中引用

```yaml
apiVersion: gateway.networking.k8s.io/v1
kind: HTTPRoute
spec:
  rules:
    - filters:
        - type: ExtensionRef
          extensionRef:
            group: extension.gateway.flomesh.io
            kind: Filter
            name: fsm-jwt-auth-filter
      backendRefs:
        - name: my-service
          port: 8080
```

## 配置参数

| 参数 | 类型 | 默认值 | 说明 |
|------|------|--------|------|
| `tokenHeader` | string | `authorization` | 提取 token 的 HTTP 头名称 |
| `tokenScheme` | string | `Bearer` | token 前缀，提取时会剥离 |
| `issuer` | string | `""` | 期望的签发者，空则跳过检查 |
| `audience` | string | `""` | 期望的接收方，空则跳过检查 |
| `requireExp` | bool | `true` | 是否要求 `exp` 声明必须存在 |
| `clockSkewSeconds` | number | `0` | 时钟偏差容忍（秒），影响 exp/nbf 检查 |
| `denyStatusCode` | number | `401` | 认证失败时返回的 HTTP 状态码 |
| `denyBody` | string | `Unauthorized` | 认证失败时返回的响应体 |
| `forwardClaims` | bool | `false` | 是否将 JWT 声明转发为请求头 |
| `forwardClaimPrefix` | string | `X-Auth-` | 转发请求头的前缀 |
| `jwksUri` | string | - | (可选) JWKS 端点，用于签名验证 |
| `secret` | string | - | (可选) HMAC 共享密钥 |
| `failOpen` | bool | `false` | (可选) 签名验证失败时是否放行 |

## JWT 验证流程

```
请求到达 HTTPRoute 规则
  │
  ▼
[提取 tokenHeader 中的值]
  │
  ▼
[剥离 tokenScheme 前缀] ── 不是预期前缀 ──▶ 401
  │
  ▼
[三段式结构检查]（header.payload.signature）── 格式错误 ──▶ 401
  │
  ▼
[Base64url 解码 header + payload] ── 解码失败 ──▶ 401
  │
  ▼
[alg 检查] ── alg == "none" ──▶ 401（安全强制）
  │
  ▼
[exp 必存在?]（requireExp=true 时）── 缺失 ──▶ 401
  │
  ▼
[exp 未过期?]（now - clockSkew >= exp）── 已过期 ──▶ 401
  │
  ▼
[nbf 已生效?]（now < nbf - clockSkew）── 未生效 ──▶ 401
  │
  ▼
[iss 匹配?]（issuer 非空时）── 不匹配 ──▶ 401
  │
  ▼
[aud 匹配?]（audience 非空时，支持单值和数组）── 不匹配 ──▶ 401
  │
  ▼
[转发 claims 为请求头]（forwardClaims=true 时）
  sub  → {prefix}Subject
  iss  → {prefix}Issuer
  aud  → {prefix}Audience
  jti  → {prefix}JwtId
  │
  ▼
放行至后端
```

拒绝时返回 `HTTP 401`，附带 `WWW-Authenticate: Bearer` 头。

## Pipy 脚本实现细节

### 脚本入口

```js
export default function (config) {
  // config 是 FilterConfig.spec.config 解析后的扁平 map
  // 例如: config.tokenHeader === "authorization"
  // 注意: 不是 config.jwtAuth.tokenHeader（通用 FilterConfig 不包层 key）

  return pipeline($=>$
    // ... 验证逻辑
  )
}
```

### Base64url 解码

Pipy pjs 不支持正则字面量 `/pattern/`，使用 `split().join()` 替代：

```js
str = str.split('-').join('+').split('_').join('/')
```

### 拒绝请求

通过 `.replaceData().replaceMessage()` 终止请求（参考 FSM 内置 `RequestTermination.js`）：

```js
new Message(
  { status: 401, headers: { 'WWW-Authenticate': 'Bearer' } },
  'Unauthorized'
)
```

### 注意事项

1. **`console.log` 在 init 阶段不可用**：filter 函数在路由初始化时通过 `pipy.import()` 加载执行，此时 `console` 可能尚未就绪。调试时使用副作用验证（如注入测试头）。
2. **`return new Message(...)` 在 `handleMessageStart` 回调中无效**：Pipy 的 `handleMessageStart` 是事件回调，返回值被忽略。必须通过 `.replaceData().replaceMessage()` 或 `.pipe()` 分支来真正终止请求。
3. **签名验证未实现**：当前版本仅验证声明（claims），不验证 JWT 签名。`jwksUri` 和 `secret` 参数预留，待 Pipy crypto 支持后接入。

## 测试

```bash
# 无 token → 401
curl -v http://gateway/api/greeting
# 预期: HTTP 401, WWW-Authenticate: Bearer

# 有效 token → 200，claims 转发为请求头
curl -v -H "Authorization: Bearer <valid-jwt>" http://gateway/api/greeting
# 预期: HTTP 200, x-auth-subject: user-123, x-auth-issuer: https://auth.example.com

# 过期 token → 401
curl -v -H "Authorization: Bearer <expired-jwt>" http://gateway/api/greeting
# 预期: HTTP 401

# alg: none → 401
curl -v -H "Authorization: Bearer <alg-none-jwt>" http://gateway/api/greeting
# 预期: HTTP 401
```

## 文件清单

```
hy-nacos-demo/
├── fsm-jwt-auth-filterdefinition.yaml   # FilterDefinition CRD
├── fsm-jwt-auth-filterconfig.yaml       # FilterConfig CRD
└── docs/
    └── fsm-jwt-auth.md                  # 本文档
```

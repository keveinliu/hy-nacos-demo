# hy-nacos-demo — 微服务 Demo（Spring Boot + HTTP + Nacos）

## 技术栈

- **JDK**: 17
- **Spring Boot**: 2.7.18
- **Nacos**: 2.2.3
- **Spring Cloud Alibaba**: 2021.0.6.2

## 项目结构

```
hy-nacos-demo/
├── common/                   # 共享 HTTP header / B3 tracing 工具
├── service-a/                # 服务A (HTTP:8081)
│   └── Dockerfile
├── service-b/                # 服务B (HTTP:8082)
│   └── Dockerfile
├── service-c/                # 服务C (HTTP:8083)
│   └── Dockerfile
├── k8s/                      # Kubernetes 部署 manifests
├── docker-compose.yml        # 完整服务栈（Nacos + 三个服务）
└── pom.xml
```

## 前置依赖

- JDK 17
- Maven 3.8+
- Docker 20.10+

---

## 方式一：本地直接运行

### 1. 启动 Nacos

```bash
docker-compose up -d nacos
```

### 2. 编译

```bash
mvn clean package -DskipTests
```

### 3. 启动服务（分三个终端，按 C → B → A 顺序）

```bash
# 终端1 - Service C（叶子服务，先启动）
ROUTING_UNIT=unit-1 ROUTING_IDC=idc-1 \
  NACOS_USERNAME=nacos NACOS_PASSWORD=nacos NACOS_NAMESPACE= \
  java -jar service-c/target/service-c-1.0-SNAPSHOT.jar

# 终端2 - Service B
ROUTING_UNIT=unit-1 ROUTING_IDC=idc-1 \
  NACOS_USERNAME=nacos NACOS_PASSWORD=nacos NACOS_NAMESPACE= \
  java -jar service-b/target/service-b-1.0-SNAPSHOT.jar

# 终端3 - Service A（入口服务，最后启动）
ROUTING_UNIT=unit-1 ROUTING_IDC=idc-1 \
  NACOS_USERNAME=nacos NACOS_PASSWORD=nacos NACOS_NAMESPACE= \
  java -jar service-a/target/service-a-1.0-SNAPSHOT.jar
```

---

## 方式二：Docker 镜像构建

三个服务打包到**同一镜像** `nacos-service`，通过容器启动时传入的 args 决定运行哪个 jar。

### 一键构建脚本（推荐）

```bash
bash build.sh
```

脚本会自动完成：用 Docker 容器编译 jar → 构建统一镜像 `nacos-service:0.1`。

---

### 手动分步执行

#### 步骤1：用 Docker 容器编译 jar（不依赖宿主机 JDK 版本）

```bash
docker run --rm \
  --security-opt seccomp=unconfined \
  -v "$(pwd)":/workspace \
  -v "$HOME/.m2":/root/.m2 \
  -w /workspace \
  -e MAVEN_OPTS="-Xmx512m -Xms256m -XX:+UseSerialGC" \
  maven:3.9-eclipse-temurin-17 \
  mvn clean package -DskipTests -q
```

> `-v "$HOME/.m2":/root/.m2` 挂载本地 Maven 仓库缓存，避免每次重复下载依赖。

编译完成后各服务的 jar 位于：

```
service-a/target/service-a-1.0-SNAPSHOT.jar
service-b/target/service-b-1.0-SNAPSHOT.jar
service-c/target/service-c-1.0-SNAPSHOT.jar
```

#### 步骤2：构建统一镜像

```bash
docker build -t nacos-service:0.1 .
```

#### 步骤3：启动容器（通过 args 选择服务）

```bash
# 启动 Service C
docker run -e NACOS_ADDR=<nacos-ip>:8848 -e NACOS_USERNAME=nacos \
  -e NACOS_PASSWORD=nacos -e NACOS_NAMESPACE=<namespace-id> \
  -e ROUTING_UNIT=unit-1 -e ROUTING_IDC=idc-1 \
  -p 8083:8083 nacos-service:0.1 service-c.jar

# 启动 Service B
docker run -e NACOS_ADDR=<nacos-ip>:8848 -e NACOS_USERNAME=nacos \
  -e NACOS_PASSWORD=nacos -e NACOS_NAMESPACE=<namespace-id> \
  -e ROUTING_UNIT=unit-1 -e ROUTING_IDC=idc-1 \
  -p 8082:8082 nacos-service:0.1 service-b.jar

# 启动 Service A
docker run -e NACOS_ADDR=<nacos-ip>:8848 -e NACOS_USERNAME=nacos \
  -e NACOS_PASSWORD=nacos -e NACOS_NAMESPACE=<namespace-id> \
  -e ROUTING_UNIT=unit-1 -e ROUTING_IDC=idc-1 \
  -p 8081:8081 nacos-service:0.1 service-a.jar
```

### 一键启动完整服务栈（docker-compose）

```bash
docker-compose up
```

### 步骤3：一键启动完整服务栈

```bash
# 使用 docker-compose 启动（会自动 build 镜像）
ROUTING_UNIT=unit-1 ROUTING_IDC=idc-1 \
  docker-compose up
```

或先 build 再 up：

```bash
docker-compose build
docker-compose up
```

---

## 测试验证

### 正常调用（完整调用链 A → B → C）

```bash
curl -H "x-routing-unit: unit-1" \
     -H "x-routing-idc: idc-1" \
     "http://localhost:8081/api/greeting?name=test"
```

### 路由 header 不校验

```bash
curl -H "x-routing-unit: unit-2" \
     "http://localhost:8081/api/greeting?name=test"
# x-routing-unit 和 x-routing-idc 仅透传，不做匹配校验
```

### B3 header 透传并生成新 span

```bash
curl -H "x-b3-traceid: 463ac35c9f6413ad48485a3953bb6124" \
     -H "x-b3-spanid: a2fb4a1d1a96d312" \
     -H "x-b3-sampled: 1" \
     "http://localhost:8081/api/greeting?name=test"
# 预期：traceId 保持不变，service-a/service-b/service-c 分别返回新的 spanId，
# 且下游 parentSpanId 等于上游 spanId。
```

### 无 header（允许通过）

```bash
curl "http://localhost:8081/api/greeting?name=test"
# 预期返回 200
```

### 查看 Nacos 注册信息（验证 unit/idc metadata）

```bash
curl "http://localhost:8848/nacos/v1/ns/instance/list?serviceName=service-a"
```

---

## 环境变量

| 变量名 | 说明 | 默认值 |
|--------|------|--------|
| `ROUTING_UNIT` | 注册到 Nacos 的单元 metadata | 空 |
| `ROUTING_IDC` | 注册到 Nacos 的机房 metadata | 空 |
| `NACOS_ADDR` | Nacos 服务地址 | `127.0.0.1:8848` |
| `NACOS_USERNAME` | Nacos 用户名 | `nacos` |
| `NACOS_PASSWORD` | Nacos 密码 | `nacos` |
| `NACOS_NAMESPACE` | Nacos namespace ID；空值表示 public | 空 |
| `HTTP_PORT` | HTTP 监听端口 | `8081` / `8082` / `8083` |
服务只监听 HTTP 端口，Nacos 注册的也是 HTTP 端口，并通过 metadata 标记 `protocol=http`。

## 端口说明

| 服务 | HTTP 端口 |
|------|-----------|
| service-a | 8081 |
| service-b | 8082 |
| service-c | 8083 |
| Nacos | 8848 |

---

## Kubernetes 部署

```bash
# 部署
kubectl apply -f k8s/

# 查看状态
kubectl get pods,svc -n demo

# 清理
kubectl delete -f k8s/
```

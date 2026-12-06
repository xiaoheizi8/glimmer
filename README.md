# 微光 Glimmer

AI 情感陪伴应用（Android 优先）。产品定位：深夜里一个稳定、温柔、记得住你的 AI 陪伴者「顾文」。

> 本仓库为 **服务端 + 设计文档**。Android 工程（`weiguang-android`）在本地姊妹目录，后续可单独建仓或并入。

## 目录结构

```
glimmer-server/          Spring Boot 服务端（Java 21 · MyBatis-Plus · PostgreSQL）
  ├─ src/.../controller/  HTTP/SSE 接口（统一 R<T> 信封，无 ResponseEntity）
  ├─ src/.../service/     业务接口 + impl
  ├─ src/.../infra/llm/   LLM 网关封装（Qwen 主 + 豆包 Ark 路由/互备）
  ├─ db/schema.sql        全量 DDL（幂等）；db/upgrades/ 增量脚本
  └─ scripts/env-dev.ps1  本地环境变量装配（读 keys.local.txt）
weiguang-dev-plan.md      里程碑与任务拆解（M1–M4）
weiguang-db-design.md     DBA 设计（表/索引/加密边界）
weiguang-selection.md     技术选型记录
weiguang-m1-status.md     M1 联调状态与踩坑记录
weiguang-h5-prototype.html  H5 原型（含 LIVE 直连模式，可当接口验收台）
```

## 快速开始

1. JDK 21；共享 PG（或本地 PG 建库 `glimmer`）。
2. 在项目根创建 `keys.local.txt`（已被 gitignore）：百炼 `sk-` key、方舟 `ark-` key，以及 `PG_PASSWORD=` / `MAIL_PASSWORD=` 行。
3. 启动：
   ```powershell
   cd glimmer-server
   . .\scripts\env-dev.ps1
   .\mvnw.cmd spring-boot:run
   ```
4. 冒烟：`http://127.0.0.1:8080/actuator/health`，或直接浏览器打开 `weiguang-h5-prototype.html`（◍ 按钮切 LIVE）。

## 约定

- 持久层 MyBatis-Only（无 JPA / 无 Flyway）；schema 变更同时改 `db/schema.sql` 并新增 `db/upgrades/V{n}__*.sql`。
- 分层：controller(R\<T\>) → service 接口+impl → mapper；DTO 入参 / VO 出参 / entity 表映射，浅拷贝用 `BeanCopyUtils`。
- LLM 调用必须走 `LlmGateway` 封装，业务层不感知供应商。
- 密钥一律环境变量注入，源码与文档不得出现明文口令。

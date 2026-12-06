# glimmer-server

微光 · AI 情感陪伴后端（Spring Boot + Spring AI + PostgreSQL/pgvector）。

## 版本基线（固定，勿随意混搭）

| 组件 | 版本 | 说明 |
|---|---|---|
| Java | 21 | 虚拟线程 `spring.threads.virtual.enabled=true` |
| Spring Boot | **4.1.0** | Boot 4 中 web starter 更名为 `spring-boot-starter-webmvc` |
| Spring AI | **2.1.0** | 与 Boot 4.1 配套线；整线同升，不混搭 |
| Spring AI Alibaba | 2.1.0.1（待引入时） | 版本第三位对齐 Spring AI 线（SAA 2.1.0.x ↔ AI 2.1.x） |
| Maven 仓库 | `D:\dev\apache-maven-3.9.16-bin\...\repository` | `.mvn/maven.config` 用 `-Dmaven.repo.local` 强制指向共享仓库（换机器需同步改） |
| PostgreSQL | 16 + pgvector | dev 连共享服务器上的**独立数据库 `glimmer`**；备选 `docker-compose.yml` |
| MyBatis-Plus | **3.5.19**（`mybatis-plus-spring-boot4-starter`） | 持久层唯一 ORM；不用 JPA/Flyway，pgvector 走自写 TypeHandler |
| schema 管理 | `db/schema.sql`（幂等）+ `db/upgrades/V{n}__*.sql` | dev 启动自动执行；prod 手动 `psql -f`；规则见《weiguang-db-design.md》§8 |

## 快速开始

```bash
pwsh scripts/env-dev.ps1      # 从 keys.local.txt 注入模型 Key（文件在仓库根，已 gitignore）
./mvnw spring-boot:run        # dev profile：自动幂等执行 db/schema.sql（连远端 glimmer 库）
./mvnw test                   # 单测不依赖外部服务（已排除 DataSource/AI 自动配置）
java -cp <pg驱动jar> tools/DbInit.java <host> glimmer <user> <pass> src/main/resources/db/schema.sql
                              # 新环境一键建库+建表+校验（幂等）
```

## 环境变量

| 变量 | 用途 | 默认 |
|---|---|---|
| `GLIMMER_QWEN_API_KEY` | Qwen（DashScope OpenAI 兼容）主对话/视觉 | 空 |
| `GLIMMER_QWEN_BASE_URL` | 覆盖接入点 | dashscope compatible-mode |
| `GLIMMER_QWEN_MODEL` | 对话模型名（以厂商实际在售为准） | qwen-plus |
| `GLIMMER_EMBED_MODEL` | 向量模型名 | text-embedding-v3 |
| `GLIMMER_DOUBAO_API_KEY` / `GLIMMER_DOUBAO_BASE_URL` / `GLIMMER_DOUBAO_MODEL` | 豆包 Character（闲聊路由目标） | ark 端点/空 |
| `GLIMMER_TTS_URL` / `GLIMMER_TTS_API_KEY` | Qwen-Audio TTS 流式（自研客户端） | 空 |
| `GLIMMER_AES_KEY` | 对话密文 AES-256-GCM 密钥（32B Base64） | dev 有弱默认，**生产必须注入** |
| `PG_HOST` / `PG_DB` / `PG_USER` / `PG_PASSWORD` | PG 连接（默认 127.0.0.1 / glimmer / postgres / — ） | dev yml 内置，**prod 必须走环境变量** |

## 约定

- 模型供应商、路由阈值、记忆参数全部在 `application.yml` 的 `glimmer.*` 下，代码侧用 `@ConfigurationProperties(prefix="glimmer")` 绑定（待建）。
- embedding 维度 = `glimmer.memory.embedding-dim` = `db/schema.sql` 的 `vector(1024)`，换模型走新升级脚本。
- `application-dev.yml` 当前**内置了真实库口令**——若进 Git 请先挪进环境变量或加 ignore；纯本机自娱可忽略。
- 缓存只走 Spring Cache 抽象；Redis 引入条件见《weiguang-tech-stack.md》§3.6。

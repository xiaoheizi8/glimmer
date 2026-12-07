package cn.yzfy.glimmerserver.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * glimmer.* 业务配置绑定（application.yml 为唯一来源，密钥走环境变量占位）。
 */
@Data
@ConfigurationProperties(prefix = "glimmer")
public class GlimmerProperties {

    private Persona persona = new Persona();
    private Auth auth = new Auth();
    private Code code = new Code();
    private Chat chat = new Chat();
    private Provider provider = new Provider();
    private Routing routing = new Routing();
    private Memory memory = new Memory();
    private Care care = new Care();
    private Crypto crypto = new Crypto();
    private Voice voice = new Voice();
    private Upload upload = new Upload();
    private Knowledge knowledge = new Knowledge();
    private Sticker sticker = new Sticker();

    @Data
    public static class Persona {
        private String defaultId = "listener";
    }

    @Data
    public static class Auth {
        private String jwtSecret = "dev-jwt-secret-32-bytes-do-not-use";
        private long accessTtlMinutes = 120;
        private long refreshTtlDays = 30;
    }

    @Data
    public static class Code {
        private long ttlSeconds = 300;
        private long resendIntervalSeconds = 60;
    }

    @Data
    public static class Chat {
        private int historyWindow = 20;
        private long sseTimeoutSeconds = 120;
        private long firstTokenTimeoutSeconds = 15;
        /** 网关默认模型/温度：Spring AI 2.x 不再把 starter options 合并进运行时 Prompt，收敛到 glimmer 自有配置 */
        private String defaultModel = "qwen-plus";
        private Double defaultTemperature = 0.8;
        /** 带图消息走视觉模型（DashScope compatible-mode 支持 base64 data URL；账号实测 qwen3-vl-plus） */
        private String visionModel = "qwen3-vl-plus";
    }

    @Data
    public static class Upload {
        /** 本地存储根目录（量大后换对象存储，只换实现） */
        private String dir = "./data/uploads";
        private int maxMb = 10;
    }

    /** 表情包：内置 ChineseBQB manifest（jsdelivr CDN）+ 本地 <upload.dir>/stickers/ 覆盖 */
    @Data
    public static class Sticker {
        private boolean enabled = true;
        /** classpath 内置 manifest 位置（情绪 -> URL 列表，构建期预生成） */
        private String manifest = "classpath:stickers/sticker-manifest.json";
    }

    /** 陪伴领域知识库 RAG（agentscope simple）：共享领域知识，与用户长期记忆分库分权 */
    @Data
    public static class Knowledge {
        private boolean enabled = true;
        private String dir = "classpath:knowledge/*.md";
        private int topK = 2;
        /** 余弦相似度下限：陪伴知识宁缺毋滥，低分注入反而带偏语气 */
        private double minScore = 0.45;
        private int chunkChars = 400;
    }

    @Data
    public static class Routing {
        private int chitchatMaxChars = 40;
        private boolean fallbackEnabled = true;
    }

    @Data
    public static class Provider {
        private Doubao doubao = new Doubao();
    }

    @Data
    public static class Doubao {
        private String apiKey = "";
        private String baseUrl = "https://ark.cn-beijing.volces.com/api/v3";
        /** 账号实际激活的角色扮演版本（2026-12-06 实测 251128 可用、260628 未激活） */
        private String model = "doubao-seed-character-251128";
    }

    @Data
    public static class Memory {
        private int topK = 4;
        private double similarityThreshold = 0.72;
        private double decayDaily = 0.995;
        private int embeddingDim = 1024;
        /** 记忆管家：每 N 个用户轮次入队一次提炼 */
        private int everyNTurns = 4;
        /** 提炼窗口：取最近 M 条消息 */
        private int windowMessages = 12;
        /** 召回最低热度（时间衰减后） */
        private double minHeat = 0.30;
    }

    @Data
    public static class Care {
        /** 主动触发 Agent 总开关 */
        private boolean enabled = false;
        private int idleHours = 12;
        private int activeDays = 7;
        private int quietStartHour = 9;
        private int quietEndHour = 23;
        private long scanIntervalSeconds = 60;
        private int maxPerDay = 2;
        private int cooldownAfterIgnores = 3;
        private int cooldownDays = 7;
        private double minTriggerScore = 0.55;
    }

    @Data
    public static class Crypto {
        private String aesKey = "";
    }

    @Data
    public static class Voice {
        private Tts tts = new Tts();

        @Data
        public static class Tts {
            private String providerUrl = "";
            private String apiKey = "";
            private String model = "qwen3-tts-flash-realtime";
            private String voice = "Cherry";
            private double pricePer10kChars = 0.2;
        }
    }
}

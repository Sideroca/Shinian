package com.sideroca.shinian.core.ai

/** 思考档位选项：label 是界面展示名，value 是统一档位值（由 AiRequestBuilder 按厂商映射为真实参数）。 */
data class ThinkingLevelOption(
    val label: String,
    val value: String
)

/**
 * 服务商预设档案（按闪译 Providers.kt 2026-09 版对齐）。
 *
 * 所有厂商都走 OpenAI 兼容 /chat/completions + Bearer 认证；
 * 差异集中在「思考档位」参数形状、max_tokens 字段名与 stream_options 支持情况。
 */
data class ProviderPreset(
    val id: String,
    val label: String,
    /** 预填的完整请求地址（含 /chat/completions）；自定义为空 */
    val baseUrl: String,
    /** 型号候选（不限于清单，可自由输入） */
    val models: List<String>,
    /** 域名识别片段（baseUrl contains，忽略大小写） */
    val keys: List<String>,
    /** 思考档位；空 = 无思考概念 / 自定义 */
    val levels: List<ThinkingLevelOption>,
    /** 副标题提示 */
    val note: String = "",
    /** 联想别名（拼音首字母 / 中文 / 英文，空格分隔） */
    val alias: String = ""
) {
    fun matches(url: String): Boolean =
        keys.any { url.contains(it, ignoreCase = true) }

    val defaultThinkingLevel: String
        get() = levels.firstOrNull()?.value ?: "off"
}

object ProviderPresets {

    const val CUSTOM_ID = "custom"

    val qwen = ProviderPreset(
        id = "qwen",
        label = "千问 · 阿里云百炼",
        baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions",
        models = listOf(
            "qwen3.8-flash", "qwen3.8-max", "qwen3-vl-plus",
            "qwen3.7-flash", "qwen-mt-flash", "qwen-mt-plus"
        ),
        keys = listOf("dashscope", "aliyun"),
        levels = listOf(
            ThinkingLevelOption("关", "off"),
            ThinkingLevelOption("开", "on")
        ),
        note = "qwen-mt 系为翻译特化模型；qwen3.8-flash 为最新主力",
        alias = "qw 千问 通义 阿里云 百炼 dashscope aliyun"
    )

    val deepseek = ProviderPreset(
        id = "deepseek",
        label = "DeepSeek · 深度求索",
        baseUrl = "https://api.deepseek.com/chat/completions",
        models = listOf(
            "deepseek-v4.1-flash-expires-on-0910", "deepseek-flash",
            "deepseek-v4-flash-vision-exp", "deepseek-v4-pro"
        ),
        keys = listOf("deepseek"),
        levels = listOf(
            ThinkingLevelOption("关", "off"),
            ThinkingLevelOption("低", "low"),
            ThinkingLevelOption("高", "high"),
            ThinkingLevelOption("极高", "max")
        ),
        note = "",
        alias = "ds 深度求索 deepseek"
    )

    val doubao = ProviderPreset(
        id = "doubao",
        label = "豆包 · 火山方舟",
        baseUrl = "https://ark.cn-beijing.volces.com/api/v3/chat/completions",
        models = listOf(
            "doubao-seed-2-1-turbo", "doubao-seed-2-1-pro",
            "doubao-seed-2-1-pro-260628", "doubao-seed-character"
        ),
        keys = listOf("volces.com"),
        levels = listOf(
            ThinkingLevelOption("关", "off"),
            ThinkingLevelOption("自动", "auto"),
            ThinkingLevelOption("开", "on")
        ),
        note = "部分账号需使用接入点号 ep-xxx 代替模型名",
        alias = "db 豆包 火山方舟 volces ark"
    )

    val glm = ProviderPreset(
        id = "glm",
        label = "GLM · 智谱",
        baseUrl = "https://open.bigmodel.cn/api/paas/v4/chat/completions",
        models = listOf(
            "glm-5.3-flash", "glm-5.3", "glm-5.2", "glm-5", "glm-4.5-flash"
        ),
        keys = listOf("bigmodel.cn"),
        levels = listOf(
            ThinkingLevelOption("关", "off"),
            ThinkingLevelOption("低", "low"),
            ThinkingLevelOption("高", "high"),
            ThinkingLevelOption("极高", "max")
        ),
        note = "glm-5.3-flash 为多模态速档；glm-5 系强制思考（选「关」自动降为最低强度）",
        alias = "zp 智谱 清言 bigmodel zhipu"
    )

    val kimi = ProviderPreset(
        id = "kimi",
        label = "Kimi · 月之暗面",
        baseUrl = "https://api.moonshot.cn/v1/chat/completions",
        models = listOf(
            "kimi-k3", "kimi-k2.7-code",
            "kimi-k2.7-code-highspeed", "kimi-k2.6"
        ),
        keys = listOf("moonshot"),
        levels = listOf(
            ThinkingLevelOption("关", "off"),
            ThinkingLevelOption("开", "on")
        ),
        note = "kimi-k2 / moonshot-v1 已于 2026-08-31 下线",
        alias = "yl 月之暗面 moonshot"
    )

    val openai = ProviderPreset(
        id = "openai",
        label = "ChatGPT · OpenAI",
        baseUrl = "https://api.openai.com/v1/chat/completions",
        models = listOf(
            "gpt-5.2", "gpt-5.2-chat-latest", "gpt-5.2-pro", "gpt-5", "gpt-5-mini"
        ),
        keys = listOf("openai.com"),
        levels = listOf(
            ThinkingLevelOption("低", "min"),
            ThinkingLevelOption("中", "mid"),
            ThinkingLevelOption("高", "max")
        ),
        note = "国内需代理/VPN",
        alias = "gpt chatgpt openai ai"
    )

    val custom = ProviderPreset(
        id = CUSTOM_ID,
        label = "自定义",
        baseUrl = "",
        models = emptyList(),
        keys = emptyList(),
        levels = emptyList(),
        note = "任意 OpenAI 兼容服务"
    )

    val all: List<ProviderPreset> = listOf(
        qwen, deepseek, doubao, glm, kimi, openai, custom
    )

    /** 按 baseUrl 匹配预设；匹配不到 = 自定义（返回 null）。 */
    fun match(url: String): ProviderPreset? =
        all.firstOrNull { it.keys.isNotEmpty() && it.matches(url) }

    fun byId(id: String): ProviderPreset? =
        all.firstOrNull { it.id == id }
}

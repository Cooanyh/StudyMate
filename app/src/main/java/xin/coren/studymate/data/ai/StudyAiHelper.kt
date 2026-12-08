package xin.coren.studymate.data.ai

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.annotation.Keep
import androidx.core.text.HtmlCompat
import com.alibaba.fastjson2.JSON
import com.alibaba.fastjson2.JSONArray
import com.alibaba.fastjson2.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import xin.coren.studymate.core.requirePredictable
import xin.coren.studymate.data.auth.StudyHttpClient
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

enum class AiProviderPreset(
    val displayName: String,
    val baseUrl: String,
    val defaultModel: String
) {
    DEEPSEEK("DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat"),
    OPENAI("OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"),
    GEMINI("Gemini", "https://generativelanguage.googleapis.com/v1beta/openai", "gemini-2.5-flash"),
    SILICONFLOW("硅基流动", "https://api.siliconflow.cn/v1", "Qwen/Qwen2.5-7B-Instruct"),
    ARK("火山方舟", "https://ark.cn-beijing.volces.com/api/v3", "doubao-1-5-pro-32k-250115"),
    CUSTOM("自定义", "", "")
}

@Keep
@Serializable
enum class AiChannelMode {
    BYOK,
    CLOUD
}

@Keep
@Serializable
enum class AiSearchMode {
    LOCAL_FREE,
    DEEPSEEK_OFFICIAL,
    OFF
}

@Serializable
data class AiConfigEntity(
    val presetName: String = AiProviderPreset.DEEPSEEK.displayName,
    val baseUrl: String = AiProviderPreset.DEEPSEEK.baseUrl,
    val apiKey: String = "",
    val model: String = AiProviderPreset.DEEPSEEK.defaultModel,
    val isWebSearchEnabled: Boolean = true,
    val isVisionEnabled: Boolean = true,
    val isWebSearchVerified: Boolean = true,
    val isVisionVerified: Boolean = false,
    val verifiedModelSignature: String = "",
    val channelMode: AiChannelMode = AiChannelMode.CLOUD,
    val searchMode: AiSearchMode = AiSearchMode.DEEPSEEK_OFFICIAL,
    val cloudBaseUrl: String = "https://api.coren.xin/studymate"
)

data class ExtractedQuestion(
    val index: Int,
    val type: String,
    val stem: String,
    val options: List<String>,
    val images: List<String> = emptyList()
)

@Serializable
data class AnsweredQuestion(
    val index: Int,
    val answer: String
)

@Serializable
data class AiSearchResultItem(
    val title: String,
    val url: String,
    val snippet: String,
    val source: String
)

@Serializable
data class CachedAiAnswerEntry(
    val pageKey: String,
    val questionSignature: String,
    val questionCount: Int,
    val answers: List<AnsweredQuestion>,
    val searchResultsByQuestion: Map<Int, List<AiSearchResultItem>> = emptyMap(),
    val modelUsed: String = "",
    val cachedAtMillis: Long,
    val expiresAtMillis: Long
)

@Serializable
private data class CachedAiAnswerStore(
    val entries: List<CachedAiAnswerEntry> = emptyList()
)

data class AiUsageSummary(
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val totalTokens: Int = 0,
    val imageCount: Int = 0,
    val searchCount: Int = 0,
    val costLi: Long = 0L,
    val billingMonth: String = "",
    val requestCount: Int = 0
)

data class CloudPricingInfo(
    val deepseekModel: String = "deepseek-chat",
    val inputPricePer1mLi: Long = 2000L,
    val outputPricePer1mLi: Long = 8000L,
    val searchPricePerCallLi: Long = 5L,
    val isPeakNow: Boolean = true,
    val offpeakDiscountPercent: Int = 50
)

data class CloudStatusInfo(
    val authState: String,
    val billingMode: String,
    val isPrepaidSupported: Boolean,
    val creditLimitLi: Long,
    val monthlyUsage: AiUsageSummary,
    val pricing: CloudPricingInfo,
    val latestApplicationStatus: String = "NONE",
    val todayApplyCount: Int = 0
)

data class AiAnswerBatchResult(
    val answers: List<AnsweredQuestion>,
    val searchResultsByQuestion: Map<Int, List<AiSearchResultItem>>,
    val usage: AiUsageSummary?,
    val monthlyUsage: AiUsageSummary?,
    val modelUsed: String
)

object StudyAiHelper {
    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val aiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(150, TimeUnit.SECONDS)
            .writeTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private val searchClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val codeFenceRegex = Regex("""```(?:json)?\s*([\s\S]*?)```""", RegexOption.IGNORE_CASE)
    private val soResultRegex = Regex("""<h3[^>]*class="[^"]*res-title[^"]*"[^>]*>([\s\S]*?)</h3>([\s\S]{0,900})""", RegexOption.IGNORE_CASE)
    private val hrefRegex = Regex("""href=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val algoBlockRegex = Regex("""<li[^>]*class="[^"]*b_algo[^"]*"[^>]*>([\s\S]*?)</li>""", RegexOption.IGNORE_CASE)
    private val captionDivRegex = Regex("""<div[^>]*class="[^"]*b_caption[^"]*"[^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
    private val h2Regex = Regex("""<h2[^>]*>([\s\S]*?)</h2>""", RegexOption.IGNORE_CASE)
    private val pTagRegex = Regex("""<p[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
    private val scriptStyleRegex = Regex("""<(?:script|style)[^>]*>[\s\S]*?</(?:script|style)>""", RegexOption.IGNORE_CASE)
    private val htmlStripRegex = Regex("""<[^>]+>""")
    private val spaceCollapseRegex = Regex("""\s+""")

    fun loadConfig(context: Context): AiConfigEntity {
        val file = File(context.filesDir, "study_ai_config.json")
        if (!file.exists()) return AiConfigEntity()
        return runCatching {
            jsonCodec.decodeFromString<AiConfigEntity>(file.readText())
        }.getOrDefault(AiConfigEntity())
    }

    fun saveConfig(context: Context, config: AiConfigEntity) {
        val file = File(context.filesDir, "study_ai_config.json")
        file.writeText(jsonCodec.encodeToString(config))
    }

    @SuppressLint("HardwareIds")
    fun getStableDeviceId(context: Context): String {
        val androidId = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ).orEmpty()
        val raw = "$androidId:${context.packageName}"
        val bytes = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun formatYuanFromLi(costLi: Long): String {
        return String.format(Locale.US, "¥%.3f", costLi / 1000.0)
    }

    fun estimateBatchCostLi(
        questionCount: Int,
        imageCount: Int,
        isOfficialSearch: Boolean,
        pricing: CloudPricingInfo
    ): Long {
        if (questionCount <= 0) return 0L
        val estPromptTokens = questionCount * 240.0 + imageCount * 650.0
        val estCompletionTokens = questionCount * 90.0
        val searchCalls = if (isOfficialSearch) questionCount else 0
        val factor = if (pricing.isPeakNow) 1.0 else (pricing.offpeakDiscountPercent.coerceIn(10, 100) / 100.0)
        val total = (estPromptTokens / 1_000_000.0) * pricing.inputPricePer1mLi * factor +
            (estCompletionTokens / 1_000_000.0) * pricing.outputPricePer1mLi * factor +
            searchCalls * pricing.searchPricePerCallLi
        return total.roundToLong().coerceAtLeast(1L)
    }

    private fun loadTokenMap(context: Context): MutableMap<String, String> {
        val file = File(context.filesDir, "study_cloud_tokens.json")
        if (!file.exists()) return mutableMapOf()
        return runCatching {
            jsonCodec.decodeFromString<Map<String, String>>(file.readText()).toMutableMap()
        }.getOrDefault(mutableMapOf())
    }

    fun loadCloudDeviceToken(context: Context, puid: Int): String {
        if (puid <= 0) return ""
        return loadTokenMap(context)[puid.toString()].orEmpty()
    }

    fun saveCloudDeviceToken(context: Context, puid: Int, token: String) {
        if (puid <= 0 || token.isBlank()) return
        val map = loadTokenMap(context)
        map[puid.toString()] = token
        val file = File(context.filesDir, "study_cloud_tokens.json")
        file.writeText(jsonCodec.encodeToString<Map<String, String>>(map))
    }

    private fun parseUsageSummary(obj: JSONObject?): AiUsageSummary {
        if (obj == null) return AiUsageSummary()
        return AiUsageSummary(
            promptTokens = obj.getIntValue("promptTokens"),
            completionTokens = obj.getIntValue("completionTokens"),
            totalTokens = obj.getIntValue("totalTokens"),
            imageCount = obj.getIntValue("imageCount"),
            searchCount = obj.getIntValue("searchCount"),
            costLi = obj.getLongValue("costLi"),
            billingMonth = obj.getString("billingMonth").orEmpty(),
            requestCount = obj.getIntValue("requestCount")
        )
    }

    private fun parsePricingInfo(obj: JSONObject?): CloudPricingInfo {
        if (obj == null) return CloudPricingInfo()
        return CloudPricingInfo(
            deepseekModel = obj.getString("deepseekModel").orEmpty().ifBlank { "deepseek-chat" },
            inputPricePer1mLi = obj.getLongValue("inputPricePer1mLi").takeIf { it > 0 } ?: 2000L,
            outputPricePer1mLi = obj.getLongValue("outputPricePer1mLi").takeIf { it > 0 } ?: 8000L,
            searchPricePerCallLi = obj.getLongValue("searchPricePerCallLi").takeIf { it >= 0 } ?: 5L,
            isPeakNow = if (obj.containsKey("isPeakNow")) obj.getBooleanValue("isPeakNow") else true,
            offpeakDiscountPercent = obj.getIntValue("offpeakDiscountPercent").takeIf { it in 10..100 } ?: 50
        )
    }

    suspend fun fetchCloudStatus(
        context: Context,
        config: AiConfigEntity,
        puid: Int
    ): Result<CloudStatusInfo> = withContext(Dispatchers.IO) {
        runCatching {
            requirePredictable(puid > 0) { "请先登录学习通账号" }
            val base = config.cloudBaseUrl.trim().trimEnd('/')
            requirePredictable(base.startsWith("http")) { "云端网关地址无效" }
            val deviceId = getStableDeviceId(context)
            val deviceToken = loadCloudDeviceToken(context, puid)
            val url = "$base/v1/cloud/status?puid=$puid&deviceId=${URLEncoder.encode(deviceId, "UTF-8")}"
            val req = Request.Builder()
                .get()
                .url(url)
                .apply {
                    if (deviceToken.isNotBlank()) {
                        header("x-device-token", deviceToken)
                    }
                }
                .build()
            aiClient.newCall(req).execute().use { resp ->
                val raw = resp.body.string()
                requirePredictable(resp.isSuccessful) { "查询云端状态失败 (${resp.code})" }
                val root = JSONObject.parseObject(raw)
                requirePredictable(root?.getBooleanValue("ok") == true) {
                    root?.getString("message") ?: "查询云端状态失败"
                }
                CloudStatusInfo(
                    authState = root?.getString("authState") ?: "NOT_AUTHORIZED",
                    billingMode = root?.getString("billingMode") ?: "POSTPAID",
                    isPrepaidSupported = root?.getBooleanValue("isPrepaidSupported") ?: false,
                    creditLimitLi = root?.getLongValue("creditLimitLi") ?: 0L,
                    monthlyUsage = parseUsageSummary(root?.getJSONObject("monthlyUsage")),
                    pricing = parsePricingInfo(root?.getJSONObject("settings")),
                    latestApplicationStatus = root?.getString("latestApplicationStatus") ?: "NONE",
                    todayApplyCount = root?.getIntValue("todayApplyCount") ?: 0
                )
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    suspend fun submitCloudApplication(
        context: Context,
        config: AiConfigEntity,
        puid: Int,
        name: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            requirePredictable(puid > 0) { "请先登录学习通账号" }
            val base = config.cloudBaseUrl.trim().trimEnd('/')
            requirePredictable(base.startsWith("http")) { "云端网关地址无效" }
            val payload = JSONObject().apply {
                put("puid", puid.toString())
                put("name", name.trim())
                put("deviceId", getStableDeviceId(context))
                put("deviceModel", "${Build.BRAND} ${Build.MODEL}".trim())
            }
            val req = Request.Builder()
                .url("$base/v1/cloud/apply")
                .post(payload.toJSONString().toRequestBody(jsonMediaType))
                .build()
            aiClient.newCall(req).execute().use { resp ->
                val raw = resp.body.string()
                val root = runCatching { JSONObject.parseObject(raw) }.getOrNull()
                requirePredictable(resp.isSuccessful && root?.getBooleanValue("ok") == true) {
                    root?.getString("message") ?: "提交申请失败 (${resp.code})"
                }
                val remaining = root?.getIntValue("remainingToday") ?: 0
                "申请已提交，今日还可申请 $remaining 次"
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    suspend fun bindCloudDevice(
        context: Context,
        config: AiConfigEntity,
        puid: Int
    ): Result<CloudStatusInfo> = withContext(Dispatchers.IO) {
        runCatching {
            requirePredictable(puid > 0) { "请先登录学习通账号" }
            val base = config.cloudBaseUrl.trim().trimEnd('/')
            val deviceId = getStableDeviceId(context)
            val existingToken = loadCloudDeviceToken(context, puid)
            val payload = JSONObject().apply {
                put("puid", puid.toString())
                put("deviceId", deviceId)
                put("deviceModel", "${Build.BRAND} ${Build.MODEL}".trim())
                if (existingToken.isNotBlank()) {
                    put("deviceToken", existingToken)
                }
            }
            val req = Request.Builder()
                .url("$base/v1/cloud/bind")
                .post(payload.toJSONString().toRequestBody(jsonMediaType))
                .build()
            aiClient.newCall(req).execute().use { resp ->
                val raw = resp.body.string()
                val root = runCatching { JSONObject.parseObject(raw) }.getOrNull()
                requirePredictable(resp.isSuccessful && root?.getBooleanValue("ok") == true) {
                    root?.getString("message") ?: "绑定设备失败 (${resp.code})"
                }
                val newToken = root?.getString("deviceToken").orEmpty()
                if (newToken.isNotBlank()) {
                    saveCloudDeviceToken(context, puid, newToken)
                }
                CloudStatusInfo(
                    authState = "BOUND",
                    billingMode = root?.getString("billingMode") ?: "POSTPAID",
                    isPrepaidSupported = root?.getBooleanValue("isPrepaidSupported") ?: false,
                    creditLimitLi = root?.getLongValue("creditLimitLi") ?: 0L,
                    monthlyUsage = parseUsageSummary(root?.getJSONObject("monthlyUsage")),
                    pricing = parsePricingInfo(root?.getJSONObject("settings"))
                )
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    fun isModelVisionCapable(model: String): Boolean {
        val m = model.trim().lowercase()
        if (m.isBlank()) return false
        val visionKeywords = listOf(
            "gpt-4o",
            "gpt-4.1",
            "gpt-4-turbo",
            "gpt-5",
            "gemini",
            "claude-3",
            "claude-sonnet-4",
            "claude-opus-4",
            "vision",
            "-vl",
            "_vl",
            "qwen-vl",
            "qwen2-vl",
            "qwen2.5-vl",
            "glm-4v",
            "doubao-1-5-vision",
            "doubao-vision",
            "internvl"
        )
        return visionKeywords.any { m.contains(it) }
    }

    fun buildModelSignature(baseUrl: String, model: String): String {
        return "${baseUrl.trim().trimEnd('/')}|${model.trim()}"
    }

    suspend fun testConnection(config: AiConfigEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.baseUrl.trim().trimEnd('/')
            requirePredictable(base.startsWith("http")) { "接口地址必须以 http:// 或 https:// 开头" }
            requirePredictable(config.apiKey.isNotBlank()) { "请填写 API Key" }
            requirePredictable(config.model.isNotBlank()) { "请填写模型名称" }
            val payload = JSONObject().apply {
                put("model", config.model.trim())
                put("max_tokens", 16)
                put("temperature", 0.0)
                put("messages", JSONArray().apply {
                    add(JSONObject().apply {
                        put("role", "user")
                        put("content", "请只回复：OK")
                    })
                })
            }
            val request = Request.Builder()
                .url("$base/chat/completions")
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .post(payload.toJSONString().toRequestBody(jsonMediaType))
                .build()
            aiClient.newCall(request).execute().use { response ->
                val raw = response.body.string()
                requirePredictable(response.isSuccessful) {
                    "HTTP ${response.code}: ${raw.take(140)}"
                }
                val content = JSONObject.parseObject(raw)
                    ?.getJSONArray("choices")
                    ?.getJSONObject(0)
                    ?.getJSONObject("message")
                    ?.getString("content")
                    ?.trim()
                    .orEmpty()
                requirePredictable(content.isNotBlank()) { "模型返回为空" }
                "连接成功（${config.model.trim()}）"
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    suspend fun testWebSearch(config: AiConfigEntity? = null): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            if (config != null &&
                config.searchMode == AiSearchMode.DEEPSEEK_OFFICIAL &&
                config.apiKey.isNotBlank()
            ) {
                val base = config.baseUrl.trim().trimEnd('/').ifBlank { AiProviderPreset.DEEPSEEK.baseUrl }
                val items = searchDeepSeekOfficial(base, config.apiKey, "SWOT分析法 概念")
                if (items.isNotEmpty()) {
                    return@runCatching "DeepSeek 官方搜索可用（命中 ${items.size} 条）"
                }
            }
            val items = searchLocalWeb("SWOT分析法 概念")
            requirePredictable(items.isNotEmpty()) { "未获取到搜索结果，请检查网络" }
            "本地搜索可用（命中 ${items.size} 条）"
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    suspend fun testVision(config: AiConfigEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val base = config.baseUrl.trim().trimEnd('/')
            requirePredictable(base.startsWith("http")) { "请先填写有效的接口地址" }
            requirePredictable(config.apiKey.isNotBlank()) { "请先填写 API Key" }
            val model = config.model.trim()
            requirePredictable(model.isNotBlank()) { "请先填写模型名称" }
            val testDataUri = createVisionTestPngDataUri()
            val payload = JSONObject().apply {
                put("model", model)
                put("max_tokens", 16)
                put("temperature", 0.0)
                put("messages", JSONArray().apply {
                    add(JSONObject().apply {
                        put("role", "user")
                        put("content", JSONArray().apply {
                            add(JSONObject().apply {
                                put("type", "text")
                                put("text", "请识别图片中的字母并只输出这两个字母，不要输出其他任何内容。")
                            })
                            add(JSONObject().apply {
                                put("type", "image_url")
                                put("image_url", JSONObject().apply {
                                    put("url", testDataUri)
                                })
                            })
                        })
                    })
                })
            }
            val request = Request.Builder()
                .url("$base/chat/completions")
                .header("Authorization", "Bearer ${config.apiKey.trim()}")
                .post(payload.toJSONString().toRequestBody(jsonMediaType))
                .build()
            aiClient.newCall(request).execute().use { response ->
                val raw = response.body.string()
                requirePredictable(response.isSuccessful) {
                    "当前模型不支持图片输入 (${response.code})"
                }
                val content = JSONObject.parseObject(raw)
                    ?.getJSONArray("choices")
                    ?.getJSONObject(0)
                    ?.getJSONObject("message")
                    ?.getString("content")
                    ?.trim()
                    .orEmpty()
                requirePredictable(content.contains("AB", ignoreCase = true)) {
                    "模型未能正确识别测试图片内容（返回：${content.take(24)}）"
                }
                "图片识图可用"
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }
    }

    private fun createVisionTestPngDataUri(): String {
        val bitmap = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 36f
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("AB", 60f, 42f, paint)
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        bitmap.recycle()
        val b64 = Base64.encodeToString(stream.toByteArray(), Base64.NO_WRAP)
        return "data:image/png;base64,$b64"
    }

    private fun cleanHtmlSnippet(raw: String): String {
        val noScript = scriptStyleRegex.replace(raw, " ")
        val stripped = htmlStripRegex.replace(noScript, " ")
        val decoded = HtmlCompat.fromHtml(stripped, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
        return spaceCollapseRegex.replace(decoded, " ").trim()
    }

    private fun fetchSearchHtml(url: String): String {
        val req = Request.Builder()
            .get()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            )
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .build()
        return searchClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use ""
            resp.body.string()
        }
    }

    private fun cleanSearchQuery(query: String): String {
        return query
            .replace(Regex("""^\d+[.、\s]*"""), "")
            .replace(Regex("""[（(]\s*(?:单选题|多选题|判断题|填空题|简答题|论述题|案例分析|主题讨论|必答|\d+(?:\.\d+)?分)\s*[)）]"""), "")
            .replace(spaceCollapseRegex, " ")
            .trim()
            .take(80)
    }

    private fun searchDeepSeekOfficial(
        baseUrl: String,
        apiKey: String,
        query: String
    ): List<AiSearchResultItem> {
        val cleaned = cleanSearchQuery(query)
        if (cleaned.isBlank() || apiKey.isBlank()) return emptyList()
        return runCatching {
            val base = baseUrl.trim().trimEnd('/')
            val payload = JSONObject().apply {
                put("query", cleaned)
                put("count", 5)
                put("need_content", false)
            }
            val req = Request.Builder()
                .url("$base/tools/search")
                .header("Authorization", "Bearer ${apiKey.trim()}")
                .post(payload.toJSONString().toRequestBody(jsonMediaType))
                .build()
            searchClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val root = JSONObject.parseObject(resp.body.string()) ?: return@use emptyList()
                val arr = root.getJSONArray("results") ?: return@use emptyList()
                buildList {
                    for (i in arr.indices) {
                        val obj = arr.getJSONObject(i) ?: continue
                        val title = obj.getString("title")?.trim().orEmpty()
                        val url = obj.getString("url")?.trim().orEmpty()
                        val snippet = (obj.getString("summary") ?: obj.getString("snippet"))
                            ?.trim()
                            ?.take(240)
                            .orEmpty()
                        if (title.isNotBlank() || snippet.isNotBlank()) {
                            add(AiSearchResultItem(title, url, snippet, "DeepSeek"))
                        }
                        if (size >= 5) break
                    }
                }
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList())
    }

    private fun searchLocalWeb(query: String): List<AiSearchResultItem> {
        return runCatching {
            val cleanedQuery = cleanSearchQuery(query)
            if (cleanedQuery.isBlank()) return emptyList()
            val encoded = URLEncoder.encode(cleanedQuery, "UTF-8")

            val soHtml = runCatching {
                fetchSearchHtml("https://m.so.com/s?q=$encoded")
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrDefault("")
            val soResults = if (soHtml.isNotBlank()) {
                buildList {
                    for (match in soResultRegex.findAll(soHtml)) {
                        val title = cleanHtmlSnippet(match.groupValues[1])
                        if (title.isBlank() || title.contains("猜您关注") || title.contains("相关搜索")) continue
                        val href = hrefRegex.find(match.groupValues[1])?.groupValues?.getOrNull(1).orEmpty()
                        val snippet = cleanHtmlSnippet(match.groupValues[2]).take(160)
                        if (title.isNotBlank() || snippet.isNotBlank()) {
                            add(AiSearchResultItem(title, href, snippet, "360搜索"))
                        }
                        if (size >= 3) break
                    }
                }
            } else {
                emptyList()
            }
            if (soResults.isNotEmpty()) return soResults

            val bingHtml = runCatching {
                fetchSearchHtml("https://cn.bing.com/search?q=$encoded&mkt=zh-CN")
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrDefault("")
            val bingResults = if (bingHtml.isNotBlank()) {
                buildList {
                    for (match in algoBlockRegex.findAll(bingHtml)) {
                        val block = match.groupValues[1]
                        val h2Html = h2Regex.find(block)?.groupValues?.getOrNull(1).orEmpty()
                        val title = cleanHtmlSnippet(h2Html)
                        val href = hrefRegex.find(h2Html)?.groupValues?.getOrNull(1).orEmpty()
                        val rawSnippet = pTagRegex.find(block)?.groupValues?.getOrNull(1)
                            ?: captionDivRegex.find(block)?.groupValues?.getOrNull(1)
                            ?: ""
                        val snippet = cleanHtmlSnippet(rawSnippet).take(160)
                        if (title.isNotBlank() || snippet.isNotBlank()) {
                            add(AiSearchResultItem(title, href, snippet, "Bing"))
                        }
                        if (size >= 3) break
                    }
                }
            } else {
                emptyList()
            }
            if (bingResults.isNotEmpty()) return bingResults

            val baikeKey = cleanedQuery.split(Regex("""[\s,，。?？!！:：]+""")).firstOrNull { it.isNotBlank() } ?: cleanedQuery
            val baikeJson = runCatching {
                fetchSearchHtml("https://baike.baidu.com/api/openapi/BaikeLemmaCardApi?scope=103&format=json&appid=379020&bk_key=${URLEncoder.encode(baikeKey, "UTF-8")}")
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrDefault("")
            if (baikeJson.isBlank()) return emptyList()
            val obj = JSONObject.parseObject(baikeJson) ?: return emptyList()
            val title = obj.getString("title")?.trim().orEmpty()
            val abstractText = obj.getString("abstract")?.trim().orEmpty()
            val url = obj.getString("url")?.trim().orEmpty()
            if (title.isNotBlank() || abstractText.isNotBlank()) {
                listOf(AiSearchResultItem(title, url, abstractText.take(180), "百度百科"))
            } else {
                emptyList()
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList())
    }

    private fun fetchImageAsDataUri(url: String): String? {
        if (url.startsWith("data:image/", ignoreCase = true)) return url
        return runCatching {
            val clientToUse = StudyHttpClient.instance?.okHttpClient ?: aiClient
            val request = Request.Builder()
                .get()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
                )
                .header("Referer", "https://mooc1.chaoxing.com/")
                .build()
            clientToUse.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                val bytes = response.body.bytes()
                if (bytes.isEmpty() || bytes.size > 4 * 1024 * 1024) return@use null
                val mime = when {
                    contentType.contains("png") || url.contains(".png", ignoreCase = true) -> "image/png"
                    contentType.contains("webp") || url.contains(".webp", ignoreCase = true) -> "image/webp"
                    contentType.contains("gif") || url.contains(".gif", ignoreCase = true) -> "image/gif"
                    else -> "image/jpeg"
                }
                val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
                "data:$mime;base64,$encoded"
            }
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrNull()
    }

    private fun executeChatCompletion(
        base: String,
        apiKey: String,
        model: String,
        userContent: Any
    ): Pair<Int, String> {
        val payload = JSONObject().apply {
            put("model", model)
            put("temperature", 0.3)
            put("messages", JSONArray().apply {
                add(JSONObject().apply {
                    put("role", "system")
                    put("content", "你是严谨且专业知识扎实的课程助教。面对主观题请分点详尽作答；最终只输出合法 JSON 数组。")
                })
                add(JSONObject().apply {
                    put("role", "user")
                    put("content", userContent)
                })
            })
        }
        val request = Request.Builder()
            .url("$base/chat/completions")
            .header("Authorization", "Bearer ${apiKey.trim()}")
            .post(payload.toJSONString().toRequestBody(jsonMediaType))
            .build()
        return aiClient.newCall(request).execute().use { response ->
            response.code to response.body.string()
        }
    }

    suspend fun answerQuestions(
        context: Context,
        config: AiConfigEntity,
        questions: List<ExtractedQuestion>,
        puid: Int? = null,
        onStatus: ((String) -> Unit)? = null
    ): AiAnswerBatchResult = withContext(Dispatchers.IO) {
        requirePredictable(questions.isNotEmpty()) { "当前页面未识别到可作答题目" }
        if (config.channelMode == AiChannelMode.CLOUD) {
            return@withContext answerWithCloudChannel(context, config, questions, puid, onStatus)
        }
        return@withContext answerWithByokChannel(config, questions, onStatus)
    }

    private suspend fun answerWithCloudChannel(
        context: Context,
        config: AiConfigEntity,
        questions: List<ExtractedQuestion>,
        puid: Int?,
        onStatus: ((String) -> Unit)?
    ): AiAnswerBatchResult {
        val activePuid = puid ?: 0
        requirePredictable(activePuid > 0) { "请先登录学习通账号后再使用云端通道" }
        val base = config.cloudBaseUrl.trim().trimEnd('/')
        requirePredictable(base.startsWith("http")) { "云端网关地址无效" }

        var deviceToken = loadCloudDeviceToken(context, activePuid)
        if (deviceToken.isBlank()) {
            onStatus?.invoke("正在为账号 $activePuid 自动绑定本机...")
            bindCloudDevice(context, config, activePuid).getOrThrow()
            deviceToken = loadCloudDeviceToken(context, activePuid)
        }
        requirePredictable(deviceToken.isNotBlank()) { "设备绑定凭证获取失败" }

        val localSearchMap = if (config.searchMode == AiSearchMode.LOCAL_FREE) {
            onStatus?.invoke("正在使用本地免费联网检索 ${questions.size} 道题目...")
            val searchSemaphore = Semaphore(3)
            coroutineScope {
                questions.map { q ->
                    async {
                        searchSemaphore.withPermit {
                            q.index to searchLocalWeb(q.stem)
                        }
                    }
                }.awaitAll().toMap()
            }
        } else {
            emptyMap()
        }

        val loadedImagesByQuestion = if (config.isVisionEnabled) {
            val imagePairs = questions.flatMap { q ->
                q.images.map { imgUrl -> q.index to imgUrl }
            }.take(12)
            if (imagePairs.isNotEmpty()) {
                onStatus?.invoke("正在加载题目图片（${imagePairs.size} 张）...")
                val imgSemaphore = Semaphore(3)
                coroutineScope {
                    imagePairs.map { (qIdx, imgUrl) ->
                        async {
                            imgSemaphore.withPermit {
                                fetchImageAsDataUri(imgUrl)?.let { qIdx to it }
                            }
                        }
                    }.awaitAll().filterNotNull().groupBy({ it.first }, { it.second })
                }
            } else {
                emptyMap()
            }
        } else {
            emptyMap()
        }

        val isOfficialSearch = config.searchMode == AiSearchMode.DEEPSEEK_OFFICIAL
        onStatus?.invoke(
            if (isOfficialSearch) {
                "正在调用云端 DeepSeek 官方搜索与推理..."
            } else {
                "正在调用云端 DeepSeek 推理作答..."
            }
        )

        val payload = JSONObject().apply {
            put("puid", activePuid.toString())
            put("deviceId", getStableDeviceId(context))
            put("isWebSearchEnabled", isOfficialSearch)
            put("isVisionEnabled", config.isVisionEnabled)
            put("questions", JSONArray().apply {
                questions.forEach { q ->
                    val localRefs = localSearchMap[q.index].orEmpty()
                    val stemWithRefs = if (localRefs.isNotEmpty()) {
                        buildString {
                            append(q.stem)
                            append("\n【本地检索参考】\n")
                            localRefs.forEach { r ->
                                append("- ${r.title}：${r.snippet}\n")
                            }
                        }
                    } else {
                        q.stem
                    }
                    add(JSONObject().apply {
                        put("index", q.index)
                        put("type", q.type)
                        put("stem", stemWithRefs)
                        put("options", JSONArray(q.options))
                        put("images", JSONArray(loadedImagesByQuestion[q.index].orEmpty()))
                    })
                }
            })
        }

        val req = Request.Builder()
            .url("$base/v1/cloud/answer")
            .header("x-device-token", deviceToken)
            .post(payload.toJSONString().toRequestBody(jsonMediaType))
            .build()

        return aiClient.newCall(req).execute().use { resp ->
            val raw = resp.body.string()
            val root = runCatching { JSONObject.parseObject(raw) }.getOrNull()
            requirePredictable(resp.isSuccessful && root?.getBooleanValue("ok") == true) {
                root?.getString("message") ?: "云端答题失败 (${resp.code})"
            }
            val answersArr = root?.getJSONArray("answers")
            val answers = buildList {
                if (answersArr != null) {
                    for (i in answersArr.indices) {
                        val item = answersArr.getJSONObject(i) ?: continue
                        val idx = item.getInteger("index") ?: continue
                        val ans = item.getString("answer")?.trim() ?: continue
                        if (ans.isNotEmpty()) {
                            add(AnsweredQuestion(index = idx, answer = ans))
                        }
                    }
                }
            }
            requirePredictable(answers.isNotEmpty()) { "云端未返回有效答案" }

            val mergedSearchMap = localSearchMap.toMutableMap()
            val cloudSearchObj = root?.getJSONObject("searchResultsByQuestion")
            if (cloudSearchObj != null) {
                for (key in cloudSearchObj.keys) {
                    val idx = key.toIntOrNull() ?: continue
                    val arr = cloudSearchObj.getJSONArray(key) ?: continue
                    val parsedList = buildList {
                        for (i in arr.indices) {
                            val o = arr.getJSONObject(i) ?: continue
                            add(
                                AiSearchResultItem(
                                    title = o.getString("title").orEmpty(),
                                    url = o.getString("url").orEmpty(),
                                    snippet = o.getString("snippet").orEmpty(),
                                    source = o.getString("source").orEmpty().ifBlank { "DeepSeek" }
                                )
                            )
                        }
                    }
                    if (parsedList.isNotEmpty()) {
                        mergedSearchMap[idx] = parsedList
                    }
                }
            }

            AiAnswerBatchResult(
                answers = answers,
                searchResultsByQuestion = mergedSearchMap,
                usage = parseUsageSummary(root?.getJSONObject("usage")),
                monthlyUsage = parseUsageSummary(root?.getJSONObject("monthlyUsage")),
                modelUsed = root?.getString("model").orEmpty().ifBlank { "deepseek-chat" }
            )
        }
    }

    private suspend fun answerWithByokChannel(
        config: AiConfigEntity,
        questions: List<ExtractedQuestion>,
        onStatus: ((String) -> Unit)?
    ): AiAnswerBatchResult {
        val base = config.baseUrl.trim().trimEnd('/')
        requirePredictable(base.startsWith("http")) { "请先在 AI 设置中填写有效的接口地址" }
        requirePredictable(config.apiKey.isNotBlank()) { "请先在 AI 设置中填写 API Key" }
        val model = config.model.trim()
        requirePredictable(model.isNotBlank()) { "请先在 AI 设置中填写模型名称" }

        var officialSearchCalls = 0
        val webReferences: Map<Int, List<AiSearchResultItem>> = when (config.searchMode) {
            AiSearchMode.OFF -> emptyMap()
            AiSearchMode.LOCAL_FREE -> {
                onStatus?.invoke("正在本地免费检索 ${questions.size} 道题目...")
                val searchSemaphore = Semaphore(3)
                coroutineScope {
                    questions.map { q ->
                        async {
                            searchSemaphore.withPermit {
                                q.index to searchLocalWeb(q.stem)
                            }
                        }
                    }.awaitAll().toMap()
                }
            }
            AiSearchMode.DEEPSEEK_OFFICIAL -> {
                onStatus?.invoke("正在调用 DeepSeek 官方搜索 ${questions.size} 道题目...")
                val searchSemaphore = Semaphore(3)
                coroutineScope {
                    questions.map { q ->
                        async {
                            searchSemaphore.withPermit {
                                val official = searchDeepSeekOfficial(base, config.apiKey, q.stem)
                                if (official.isNotEmpty()) {
                                    officialSearchCalls += 1
                                    q.index to official
                                } else {
                                    q.index to searchLocalWeb(q.stem)
                                }
                            }
                        }
                    }.awaitAll().toMap()
                }
            }
        }

        val imagePairs = questions.flatMap { q ->
            q.images.map { imgUrl -> q.index to imgUrl }
        }.take(16)

        val loadedImages = if (config.isVisionEnabled && config.isVisionVerified && imagePairs.isNotEmpty()) {
            onStatus?.invoke("正在加载题目图片（${imagePairs.size} 张）...")
            val imgSemaphore = Semaphore(3)
            coroutineScope {
                imagePairs.map { (qIdx, imgUrl) ->
                    async {
                        imgSemaphore.withPermit {
                            fetchImageAsDataUri(imgUrl)?.let { qIdx to it }
                        }
                    }
                }.awaitAll().filterNotNull()
            }
        } else {
            emptyList()
        }
        val loadedImageCountByQuestion = loadedImages.groupingBy { it.first }.eachCount()

        val questionPrompt = buildString {
            appendLine("请根据以下题目作答，并严格只返回 JSON 数组，不要输出任何额外解释。")
            appendLine("JSON 格式：[{\"index\": 0, \"answer\": \"...\"}]")
            appendLine("作答规则：")
            appendLine("1. 单选题：answer 只填选项字母（例如 \"A\"）。")
            appendLine("2. 多选题：answer 填所有正确选项字母拼接（例如 \"ACD\"）。")
            appendLine("3. 判断题：answer 只填 \"对\" 或 \"错\"（若选项是 A/B 对应正确/错误，仍请写 \"对\" 或 \"错\"）。")
            appendLine("4. 填空题：多个空请用 \"|||\" 分隔。")
            appendLine("5. 简答题/论述题/案例分析：必须给出内容充实、条理清晰、分点作答（使用 1. 2. 3. 序号列出核心要点与原理解释，每题约 180-400 字）的高质量完整回答，切勿只写一两句概括；注意 JSON 字符串内部换行请使用 \\n。")
            appendLine("6. 主题讨论：回复框为纯文本，请写出观点明确、条理清晰、语言自然得体的完整讨论回复（约 150-300 字），可用 1. 2. 3. 分点阐述，禁止使用 **、### 等 Markdown 符号。")
            appendLine("7. 连线题：按第1组序号顺序给出第2组对应选项字母，用 \"|||\" 分隔（例如 \"C|||A|||D|||B\"）。")
            appendLine("8. 选词填空：按题干中空格从前到后的顺序给出应填入的备选词原文，用 \"|||\" 分隔（例如 \"objective|||method|||result\"）。")
            appendLine()
            questions.forEach { q ->
                appendLine("题号 index=${q.index} [${q.type}]: ${q.stem}")
                if (q.options.isNotEmpty()) {
                    q.options.forEach { opt -> appendLine("  $opt") }
                }
                val imgCount = loadedImageCountByQuestion[q.index] ?: 0
                if (imgCount > 0) {
                    appendLine("  【本题附带图片：共 $imgCount 张，请结合下方对应附图作答】")
                } else if (q.images.isNotEmpty() && !(config.isVisionEnabled && config.isVisionVerified)) {
                    appendLine("  【提示：本题包含 ${q.images.size} 张图片，当前未开启识图或模型不支持图片】")
                }
                val refs = webReferences[q.index].orEmpty()
                if (refs.isNotEmpty()) {
                    appendLine("  【联网检索参考】")
                    refs.forEach { r -> appendLine("  - ${r.title}：${r.snippet}") }
                }
            }
        }

        onStatus?.invoke("正在调用 $model 推理作答...")
        val (statusCode, rawResponse) = if (loadedImages.isNotEmpty()) {
            val contentArray = JSONArray().apply {
                add(JSONObject().apply {
                    put("type", "text")
                    put("text", questionPrompt)
                })
                loadedImages.forEach { (qIdx, dataUri) ->
                    add(JSONObject().apply {
                        put("type", "text")
                        put("text", "题号 index=$qIdx 附图：")
                    })
                    add(JSONObject().apply {
                        put("type", "image_url")
                        put("image_url", JSONObject().apply {
                            put("url", dataUri)
                        })
                    })
                }
            }
            val multimodalResult = executeChatCompletion(base, config.apiKey, model, contentArray)
            if (multimodalResult.first == 400 || multimodalResult.first == 422) {
                onStatus?.invoke("当前模型不支持识图，已自动切换纯文本作答...")
                executeChatCompletion(base, config.apiKey, model, questionPrompt)
            } else {
                multimodalResult
            }
        } else {
            executeChatCompletion(base, config.apiKey, model, questionPrompt)
        }

        requirePredictable(statusCode in 200..299) {
            "AI 请求失败 ($statusCode): ${rawResponse.take(180)}"
        }

        val root = JSONObject.parseObject(rawResponse)
        val content = root?.getJSONArray("choices")
            ?.getJSONObject(0)
            ?.getJSONObject("message")
            ?.getString("content")
            ?: ""
        requirePredictable(content.isNotBlank()) { "AI 返回内容为空" }

        val cleanedJson = codeFenceRegex.find(content)?.groupValues?.getOrNull(1)?.trim()
            ?: content.trim()
        val arrayStart = cleanedJson.indexOf('[')
        val arrayEnd = cleanedJson.lastIndexOf(']')
        val jsonArraySlice = if (arrayStart >= 0 && arrayEnd > arrayStart) {
            cleanedJson.substring(arrayStart, arrayEnd + 1)
        } else {
            cleanedJson
        }
        val parsedArray = JSON.parseArray(jsonArraySlice)
        requirePredictable(parsedArray != null && parsedArray.isNotEmpty()) { "未能解析 AI 返回的答案格式" }

        val answers = buildList {
            for (i in parsedArray.indices) {
                val item = parsedArray.getJSONObject(i) ?: continue
                val idx = item.getInteger("index") ?: continue
                val ans = item.getString("answer")?.trim() ?: continue
                if (ans.isNotEmpty()) {
                    add(AnsweredQuestion(index = idx, answer = ans))
                }
            }
        }

        val usageObj = root?.getJSONObject("usage")
        val usage = AiUsageSummary(
            promptTokens = usageObj?.getIntValue("prompt_tokens") ?: 0,
            completionTokens = usageObj?.getIntValue("completion_tokens") ?: 0,
            totalTokens = usageObj?.getIntValue("total_tokens") ?: 0,
            imageCount = loadedImages.size,
            searchCount = officialSearchCalls
        )

        return AiAnswerBatchResult(
            answers = answers,
            searchResultsByQuestion = webReferences,
            usage = usage,
            monthlyUsage = null,
            modelUsed = model
        )
    }

    private const val TEMP_ANSWER_CACHE_FILE = "ai_answer_temp_cache.json"
    private const val TEMP_ANSWER_CACHE_TTL_MS = 6L * 3600_000L
    private const val TEMP_ANSWER_CACHE_MAX_ENTRIES = 20
    private val tempCacheLock = Any()
    private val tempAnswerMemoryCache = ConcurrentHashMap<String, CachedAiAnswerEntry>()

    fun normalizePageCacheKey(url: String): String {
        val raw = url.trim().substringBefore('#')
        if (raw.isEmpty()) return ""
        val httpUrl = raw.toHttpUrlOrNull() ?: return raw
        val builder = httpUrl.newBuilder()
        val ignoredParams = setOf("_", "t", "timestamp", "rnd", "random", "time")
        for (name in httpUrl.queryParameterNames) {
            if (name.lowercase(Locale.ROOT) in ignoredParams) {
                builder.removeAllQueryParameters(name)
            }
        }
        return builder.build().toString()
    }

    fun computeQuestionsSignature(questions: List<ExtractedQuestion>): String {
        val payload = questions.joinToString("\n") { q ->
            val normalizedStem = q.stem.replace(Regex("\\s+"), " ").trim()
            val normalizedOpts = q.options.joinToString("|") {
                it.replace(Regex("\\s+"), " ").trim()
            }
            "${q.index}:${q.type}:$normalizedStem:$normalizedOpts"
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(payload.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun pruneTempCacheEntries(
        entries: List<CachedAiAnswerEntry>,
        nowMillis: Long
    ): List<CachedAiAnswerEntry> {
        return entries
            .filter { it.expiresAtMillis > nowMillis && it.answers.isNotEmpty() }
            .sortedByDescending { it.cachedAtMillis }
            .take(TEMP_ANSWER_CACHE_MAX_ENTRIES)
    }

    private fun readTempCacheEntriesLocked(context: Context, nowMillis: Long): List<CachedAiAnswerEntry> {
        val file = File(context.applicationContext.cacheDir, TEMP_ANSWER_CACHE_FILE)
        val diskEntries = if (file.exists()) {
            runCatching {
                jsonCodec.decodeFromString<CachedAiAnswerStore>(file.readText()).entries
            }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val valid = pruneTempCacheEntries(diskEntries, nowMillis)
        if (valid.size != diskEntries.size && file.exists()) {
            runCatching {
                file.writeText(jsonCodec.encodeToString(CachedAiAnswerStore(valid)))
            }
        }
        tempAnswerMemoryCache.clear()
        valid.forEach { entry ->
            tempAnswerMemoryCache[entry.questionSignature] = entry
        }
        return valid
    }

    fun saveTemporaryAnswerCache(
        context: Context,
        pageUrl: String,
        questions: List<ExtractedQuestion>,
        result: AiAnswerBatchResult
    ) {
        if (result.answers.isEmpty() || questions.isEmpty()) return
        val nowMillis = System.currentTimeMillis()
        val pageKey = normalizePageCacheKey(pageUrl)
        val signature = computeQuestionsSignature(questions)
        val newEntry = CachedAiAnswerEntry(
            pageKey = pageKey,
            questionSignature = signature,
            questionCount = questions.size,
            answers = result.answers,
            searchResultsByQuestion = result.searchResultsByQuestion,
            modelUsed = result.modelUsed,
            cachedAtMillis = nowMillis,
            expiresAtMillis = nowMillis + TEMP_ANSWER_CACHE_TTL_MS
        )
        synchronized(tempCacheLock) {
            val current = readTempCacheEntriesLocked(context, nowMillis)
            val updated = pruneTempCacheEntries(
                listOf(newEntry) + current.filterNot {
                    it.questionSignature == signature || (pageKey.isNotEmpty() && it.pageKey == pageKey)
                },
                nowMillis
            )
            val file = File(context.applicationContext.cacheDir, TEMP_ANSWER_CACHE_FILE)
            runCatching {
                file.writeText(jsonCodec.encodeToString(CachedAiAnswerStore(updated)))
            }
            tempAnswerMemoryCache.clear()
            updated.forEach { entry ->
                tempAnswerMemoryCache[entry.questionSignature] = entry
            }
        }
    }

    fun findTemporaryAnswerCache(
        context: Context,
        pageUrl: String,
        questions: List<ExtractedQuestion>? = null
    ): CachedAiAnswerEntry? {
        val nowMillis = System.currentTimeMillis()
        val pageKey = normalizePageCacheKey(pageUrl)
        val signature = questions?.takeIf { it.isNotEmpty() }?.let { computeQuestionsSignature(it) }
        synchronized(tempCacheLock) {
            val valid = readTempCacheEntriesLocked(context, nowMillis)
            if (signature != null) {
                valid.firstOrNull { it.questionSignature == signature }?.let { return it }
            }
            if (pageKey.isNotEmpty()) {
                return valid.firstOrNull { it.pageKey == pageKey }
            }
            return null
        }
    }
}


package xin.coren.studymate.data.auth

import android.content.Context
import android.webkit.CookieManager
import com.alibaba.fastjson2.JSON
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import xin.coren.studymate.core.checkPredictable
import xin.coren.studymate.core.requirePredictable
import xin.coren.studymate.data.model.SavedCookie
import xin.coren.studymate.data.model.StudyUserSession
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class StudyUserEntity(
    val puid: Int,
    val name: String,
    val phoneNumber: String,
    val schoolName: String,
    val fid: Int
)

class StudyHttpClient private constructor(
    val userEntity: StudyUserEntity,
    val okHttpClient: OkHttpClient,
    private val cookieJar: PersistentMemoryCookieJar
) {
    val puid: Int
        get() = userEntity.puid

    val name: String
        get() = userEntity.name

    val configuredFid: Int
        get() = userEntity.fid

    val userAgent: String
        get() = DEFAULT_USER_AGENT

    fun newCall(request: Request): okhttp3.Call = okHttpClient.newCall(request)

    fun getAllCookies(): List<Cookie> = cookieJar.getAllCookies()

    fun syncCookiesToWebView() {
        val manager = CookieManager.getInstance()
        manager.setAcceptCookie(true)
        getAllCookies().forEach { cookie ->
            val domain = cookie.domain.trimStart('.')
            val url = "https://$domain/"
            val header = "${cookie.name}=${cookie.value}; path=${cookie.path}"
            manager.setCookie(url, header)
        }
        manager.flush()
    }

    private class PersistentMemoryCookieJar(
        initialCookies: List<SavedCookie>
    ) : CookieJar {
        private val store = ConcurrentHashMap<String, Cookie>()

        init {
            val now = System.currentTimeMillis()
            initialCookies.forEach { saved ->
                if (saved.expiresAt > now) {
                    val builder = Cookie.Builder()
                        .name(saved.name)
                        .value(saved.value)
                        .path(saved.path.ifBlank { "/" })
                        .expiresAt(saved.expiresAt)
                    if (saved.isHostOnly) {
                        builder.hostOnlyDomain(saved.domain.trimStart('.'))
                    } else {
                        builder.domain(saved.domain.trimStart('.'))
                    }
                    if (saved.isSecure) builder.secure()
                    if (saved.isHttpOnly) builder.httpOnly()
                    runCatching {
                        val cookie = builder.build()
                        store[cookieKey(cookie)] = cookie
                    }
                }
            }
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val now = System.currentTimeMillis()
            cookies.forEach { cookie ->
                val key = cookieKey(cookie)
                if (cookie.expiresAt <= now || cookie.value == "deleted") {
                    store.remove(key)
                } else {
                    store[key] = cookie
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val now = System.currentTimeMillis()
            val iterator = store.entries.iterator()
            val matched = mutableListOf<Cookie>()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                val cookie = entry.value
                if (cookie.expiresAt <= now) {
                    iterator.remove()
                    continue
                }
                if (cookie.matches(url)) {
                    matched.add(cookie)
                }
            }
            return matched
        }

        fun getAllCookies(): List<Cookie> = store.values.toList()

        fun toSavedCookies(): List<SavedCookie> = store.values.map { cookie ->
            SavedCookie(
                name = cookie.name,
                value = cookie.value,
                domain = cookie.domain,
                path = cookie.path,
                expiresAt = cookie.expiresAt,
                isSecure = cookie.secure,
                isHttpOnly = cookie.httpOnly,
                isHostOnly = cookie.hostOnly
            )
        }

        private fun cookieKey(cookie: Cookie): String =
            "${cookie.domain}|${cookie.path}|${cookie.name}"
    }

    companion object {
        private const val TRANSFER_KEY = "u2oh6Vu^HWe4_AES"
        private const val URL_LOGIN = "https://passport2.chaoxing.com/fanyalogin"
        private const val URL_USER_INFO = "https://sso.chaoxing.com/apis/login/userLogin4Uname.do"
        private const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; StudyMate) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        @Volatile
        var instance: StudyHttpClient? = null
            private set

        fun loadFromStore(context: Context): StudyHttpClient? {
            val session = StudySessionStore.getActiveSession(context) ?: return null
            if (session.cookies.isEmpty()) return null
            val jar = PersistentMemoryCookieJar(session.cookies)
            val client = buildOkHttpClient(jar)
            val entity = StudyUserEntity(
                puid = session.puid,
                name = session.name,
                phoneNumber = session.phoneNumber,
                schoolName = session.schoolName,
                fid = session.fid
            )
            return StudyHttpClient(entity, client, jar).also { instance = it }
        }

        suspend fun login(
            context: Context,
            phoneNumber: String,
            password: String
        ): StudyHttpClient = withContext(Dispatchers.IO) {
            val cleanPhone = phoneNumber.trim()
            requirePredictable(cleanPhone.isNotBlank()) { "请输入手机号" }
            requirePredictable(password.isNotBlank()) { "请输入密码" }

            val jar = PersistentMemoryCookieJar(emptyList())
            val client = buildOkHttpClient(jar)
            val encryptedPhone = encryptAes(cleanPhone)
            val encryptedPass = encryptAes(password)

            val form = FormBody.Builder()
                .add("fid", "-1")
                .add("uname", encryptedPhone)
                .add("password", encryptedPass)
                .add("refer", "https://i.chaoxing.com")
                .add("t", "true")
                .add("forbidotherlogin", "0")
                .add("validate", "")
                .add("doubleFactorLogin", "0")
                .add("independentId", "0")
                .add("independentNameId", "0")
                .build()

            val loginReq = Request.Builder()
                .url(URL_LOGIN)
                .header("User-Agent", DEFAULT_USER_AGENT)
                .post(form)
                .build()

            val loginResult = runCatching {
                client.newCall(loginReq).execute().use { resp ->
                    requirePredictable(resp.isSuccessful) { "登录请求失败 (${resp.code})" }
                    val json = JSON.parseObject(resp.body.string())
                    val status = json?.getBooleanValue("status") == true
                    val errMsg = json?.getString("msg2").orEmpty().ifBlank { "账号或密码错误" }
                    requirePredictable(status) { errMsg }
                }

                val infoReq = Request.Builder()
                    .url(URL_USER_INFO)
                    .header("User-Agent", DEFAULT_USER_AGENT)
                    .get()
                    .build()

                val entity = client.newCall(infoReq).execute().use { resp ->
                    requirePredictable(resp.isSuccessful) { "获取用户信息失败 (${resp.code})" }
                    val root = JSON.parseObject(resp.body.string())
                    val msg = root?.getJSONObject("msg")
                    checkPredictable(root?.getBooleanValue("result") == true && msg != null) {
                        "解析用户信息失败"
                    }
                    StudyUserEntity(
                        puid = msg!!.getIntValue("puid"),
                        name = msg.getString("name").orEmpty().ifBlank { cleanPhone },
                        phoneNumber = cleanPhone,
                        schoolName = msg.getString("schoolname").orEmpty(),
                        fid = msg.getIntValue("fid")
                    )
                }

                val savedSession = StudyUserSession(
                    phoneNumber = entity.phoneNumber,
                    password = password,
                    puid = entity.puid,
                    name = entity.name,
                    schoolName = entity.schoolName,
                    fid = entity.fid,
                    cookies = jar.toSavedCookies(),
                    lastLoginMillis = System.currentTimeMillis()
                )
                StudySessionStore.saveSession(context, savedSession, isSetActive = true)
                StudyHttpClient(entity, client, jar).also { instance = it }
            }
            val err = loginResult.exceptionOrNull()
            if (err is CancellationException) throw err
            loginResult.getOrThrow()
        }

        suspend fun switchAccount(context: Context, session: StudyUserSession): StudyHttpClient {
            StudySessionStore.setActivePhone(context, session.phoneNumber)
            val restored = loadFromStore(context)
            if (restored != null) {
                val isValid = withContext(Dispatchers.IO) {
                    runCatching {
                        val req = Request.Builder()
                            .url(URL_USER_INFO)
                            .header("User-Agent", DEFAULT_USER_AGENT)
                            .get()
                            .build()
                        restored.okHttpClient.newCall(req).execute().use { resp ->
                            if (!resp.isSuccessful) return@use false
                            val root = JSON.parseObject(resp.body.string())
                            root?.getBooleanValue("result") == true
                        }
                    }.getOrDefault(false)
                }
                if (isValid) return restored
            }
            if (session.password.isNotBlank()) {
                return login(context, session.phoneNumber, session.password)
            }
            return restored ?: throw IllegalStateException("该账号会话已过期，请重新登录")
        }

        fun logout(context: Context) {
            StudySessionStore.clearActive(context)
            instance = null
            runCatching {
                CookieManager.getInstance().removeAllCookies(null)
                CookieManager.getInstance().flush()
            }
        }

        private fun buildOkHttpClient(jar: PersistentMemoryCookieJar): OkHttpClient {
            return OkHttpClient.Builder()
                .cookieJar(jar)
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private fun encryptAes(plainText: String): String {
            val keyBytes = TRANSFER_KEY.toByteArray(Charsets.UTF_8)
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val iv = IvParameterSpec(keyBytes)
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, iv)
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            return Base64.getEncoder().encodeToString(encrypted)
        }
    }
}

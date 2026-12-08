package xin.coren.studymate.data.study

import android.content.Context
import android.webkit.CookieManager
import com.alibaba.fastjson2.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import xin.coren.studymate.data.model.StudyCourseInfo
import xin.coren.studymate.data.model.StudyTaskEntity
import xin.coren.studymate.data.model.StudyOverviewSnapshot
import xin.coren.studymate.data.model.StudySyncConfigEntity
import xin.coren.studymate.data.model.StudyTaskStatus
import xin.coren.studymate.data.model.StudyTaskType
import xin.coren.studymate.widget.StudyMateWidgetProvider
import xin.coren.studymate.core.HiddenCourseManager
import xin.coren.studymate.core.checkResponseThrowException
import xin.coren.studymate.data.auth.StudyHttpClient
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object StudyTaskHelper {
    fun clearMemoryCache() {
        cachedSnapshotPuid = null
        cachedCourses = emptyList()
        cachedCoursesAtMillis = 0L
        _snapshotFlow.value = null
    }

    private const val CURRENT_SCHEMA_VERSION = 7
    private const val URL_HOMEWORK_LIST = "https://mooc1-api.chaoxing.com/work/stu-work"
    private const val URL_EXAM_LIST = "https://mooc1-api.chaoxing.com/exam-ans/exam/phone/examcode"

    private val URL_COURSE_LIST =
        "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1".toHttpUrl()

    private val URL_ACTIVITY_LOAD =
        "https://mobilelearn.chaoxing.com/v2/apis/active/student/activelist?fid=0&showNotStartedActive=0".toHttpUrl()

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val htmlTagRegex = Regex("<[^>]+>")
    private val whitespaceRegex = Regex("\\s+")
    private val liBlockRegex = Regex("<li\\b([^>]*)>([\\s\\S]*?)</li>", RegexOption.IGNORE_CASE)
    private val dataAttrRegex = Regex("""data\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val pRegex = Regex("""<p\b[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
    private val spanRegex = Regex("""<span\b([^>]*)>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
    private val classAttrRegex = Regex("""class\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val dtRegex = Regex("""<dt\b[^>]*>([\s\S]*?)</dt>""", RegexOption.IGNORE_CASE)
    private val ddRegex = Regex("""<dd\b[^>]*>([\s\S]*?)</dd>""", RegexOption.IGNORE_CASE)
    private val imgSrcRegex = Regex("""<img\b[^>]*src\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val daysHoursMinutesRegex = Regex("""(\d+)\s*天(?:\s*(\d+)\s*小时)?(?:\s*(\d+)\s*分)?""")
    private val hoursMinutesRegex = Regex("""(\d+)\s*小时(?:\s*(\d+)\s*分)?""")
    private val minutesOnlyRegex = Regex("""(\d+)\s*分""")
    private val fullDateRegex = Regex("""(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val shortDateRegex = Regex("""(\d{1,2})[-/.](\d{1,2})\s+(\d{1,2}):(\d{2})""")
    private val workEncExactRegex = Regex(
        """(?:id=["']workEnc["'][^>]*value=["']([^"']+)["']|value=["']([^"']+)["'][^>]*id=["']workEnc["']|workEnc["']?\s*[:=]\s*["']([^"']+)["'])"""
    )
    private val workFrameSrcRegex = Regex("""src\s*=\s*["']([^"']*work/[^"']*)["']""", RegexOption.IGNORE_CASE)
    private val hrefAttrRegex = Regex("""href\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val anyWorkUrlRegex = Regex("""(?:https?:)?//[^"'\s<>)]*work[^"'\s<>)]*""", RegexOption.IGNORE_CASE)
    private val workEncCache = ConcurrentHashMap<Pair<Long, Int>, Pair<String, String>>()
    private val refreshScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val snapshotMergeLock = Any()
    private val subRefreshJobs = ConcurrentHashMap<StudyTaskType, Job>()
    private var globalRefreshJob: Job? = null
    private var lightRefreshJob: Job? = null
    private var cachedSnapshotPuid: Int? = null
    private var cachedCourses: List<StudyCourseInfo> = emptyList()
    private var cachedCoursesAtMillis: Long = 0L
    private var lastLightRefreshAtMillis: Long = 0L
    private val singleCourseCooldownMap = ConcurrentHashMap<Pair<Long, Int>, Long>()
    private const val COURSES_CACHE_TTL_MS = 1_800_000L
    private const val SINGLE_COURSE_COOLDOWN_MS = 15_000L
    private val _snapshotFlow = MutableStateFlow<StudyOverviewSnapshot?>(null)
    val snapshotFlow: StateFlow<StudyOverviewSnapshot?> = _snapshotFlow.asStateFlow()
    private val _isGlobalRefreshingFlow = MutableStateFlow(false)
    val isGlobalRefreshingFlow: StateFlow<Boolean> = _isGlobalRefreshingFlow.asStateFlow()
    private val _refreshingTypesFlow = MutableStateFlow<Set<StudyTaskType>>(emptySet())
    val refreshingTypesFlow: StateFlow<Set<StudyTaskType>> = _refreshingTypesFlow.asStateFlow()
    val refreshFeedbackFlow = MutableSharedFlow<String>(extraBufferCapacity = 8)
    private val desktopUserAgent =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun ensureSnapshotLoaded(context: Context, puid: Int): StudyOverviewSnapshot? {
        val existing = _snapshotFlow.value
        if (existing != null && cachedSnapshotPuid == puid) return existing
        val loaded = loadSnapshot(context.applicationContext, puid)
        cachedSnapshotPuid = puid
        _snapshotFlow.value = loaded
        return loaded
    }

    fun loadSnapshot(context: Context, puid: Int): StudyOverviewSnapshot? {
        val file = File(context.filesDir, "study_overview_$puid.json")
        if (!file.exists()) return null
        return runCatching {
            val snapshot = jsonCodec.decodeFromString<StudyOverviewSnapshot>(file.readText())
            if (snapshot.schemaVersion != CURRENT_SCHEMA_VERSION) null else snapshot
        }.getOrNull()
    }

    private fun saveSnapshot(context: Context, puid: Int, snapshot: StudyOverviewSnapshot) {
        runCatching {
            val file = File(context.filesDir, "study_overview_$puid.json")
            file.writeText(jsonCodec.encodeToString(snapshot))
            StudyMateWidgetProvider.requestUpdateAll(context)
        }
    }

    fun loadSyncConfig(context: Context): StudySyncConfigEntity {
        val file = File(context.filesDir, "study_sync_config.json")
        if (!file.exists()) return StudySyncConfigEntity()
        return runCatching {
            jsonCodec.decodeFromString<StudySyncConfigEntity>(file.readText())
        }.getOrDefault(StudySyncConfigEntity())
    }

    fun saveSyncConfig(context: Context, config: StudySyncConfigEntity) {
        runCatching {
            val file = File(context.filesDir, "study_sync_config.json")
            file.writeText(jsonCodec.encodeToString(config))
        }
    }

    fun isAutoSyncDue(
        snapshot: StudyOverviewSnapshot?,
        config: StudySyncConfigEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (snapshot == null) return true
        if (!config.isDailyAutoSyncEnabled) return false
        val times = config.resolvedSyncTimes()
        var latestDueMillis = Long.MIN_VALUE
        times.forEach { hhmm ->
            val parts = hhmm.split(":")
            val hour = parts.getOrNull(0)?.toIntOrNull() ?: 8
            val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val todayScheduledMillis = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
                set(Calendar.MINUTE, minute.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val candidateMillis = if (todayScheduledMillis <= nowMillis) {
                todayScheduledMillis
            } else {
                todayScheduledMillis - 86_400_000L
            }
            if (candidateMillis > latestDueMillis) {
                latestDueMillis = candidateMillis
            }
        }
        return latestDueMillis != Long.MIN_VALUE && snapshot.updatedAtMillis < latestDueMillis
    }

    fun syncCookiesToWebView(client: StudyHttpClient) {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        val targetUrls = listOf(
            "https://mooc1-api.chaoxing.com",
            "https://mooc2-ans.chaoxing.com",
            "https://mooc1.chaoxing.com",
            "https://mobilelearn.chaoxing.com",
            "https://i.chaoxing.com"
        )
        val mergedCookies = linkedMapOf<String, String>()
        targetUrls.forEach { url ->
            client.okHttpClient.cookieJar.loadForRequest(url.toHttpUrl()).forEach { cookie ->
                mergedCookies[cookie.name] = cookie.value
            }
        }
        val domains = listOf(
            "https://.chaoxing.com",
            "https://mooc1-api.chaoxing.com",
            "https://mooc2-ans.chaoxing.com",
            "https://mooc1.chaoxing.com",
            "https://mobilelearn.chaoxing.com",
            "https://i.chaoxing.com"
        )
        domains.forEach { domainUrl ->
            mergedCookies.forEach { (name, value) ->
                cookieManager.setCookie(domainUrl, "$name=$value; Path=/; Domain=.chaoxing.com")
            }
        }
        cookieManager.flush()
    }

    suspend fun refreshStudyOverview(
        context: Context,
        client: StudyHttpClient
    ): StudyOverviewSnapshot = withContext(Dispatchers.IO) {
        val hiddenConfig = HiddenCourseManager.configFlow.value
        val allCourses = fetchCourses(client)
        val courses = if (hiddenConfig.isHideInStudyEnabled) {
            allCourses.filterNot {
                HiddenCourseManager.isCourseHidden(it.courseId, it.classId, hiddenConfig)
            }
        } else {
            allCourses
        }

        val homeworks = runCatching {
            fetchAllHomeworks(client, allCourses)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList()).filterNot {
            HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
        }

        val exams = runCatching {
            fetchAllExams(client, allCourses)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList()).filterNot {
            HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
        }

        val semaphore = Semaphore(2)
        val activities = coroutineScope {
            courses.mapIndexed { index, course ->
                async {
                    semaphore.withPermit {
                        if (index > 0) {
                            delay(160L)
                        }
                        runCatching {
                            fetchCourseActivities(client, course)
                        }.onFailure {
                            if (it is CancellationException) throw it
                        }.getOrDefault(emptyList())
                    }
                }
            }.awaitAll().flatten()
        }

        val allTasks = (homeworks + activities + exams).distinctBy { it.id }
        val snapshot = buildOverviewSnapshot(courses.size, allTasks)
        saveSnapshot(context, client.puid, snapshot)
        snapshot
    }

    fun startGlobalRefresh(
        context: Context,
        client: StudyHttpClient,
        isManual: Boolean
    ) {
        val appContext = context.applicationContext
        if (globalRefreshJob?.isActive == true) {
            if (isManual) {
                refreshFeedbackFlow.tryEmit("总刷新正在进行中")
            }
            return
        }
        subRefreshJobs.values.forEach { it.cancel() }
        subRefreshJobs.clear()
        _refreshingTypesFlow.value = emptySet()
        _isGlobalRefreshingFlow.value = true
        globalRefreshJob = refreshScope.launch {
            runCatching {
                refreshStudyOverview(appContext, client)
            }.onSuccess { updated ->
                cachedSnapshotPuid = client.puid
                _snapshotFlow.value = updated
                if (isManual) {
                    refreshFeedbackFlow.tryEmit("已同步最新学习任务")
                }
            }.onFailure { throwable ->
                if (throwable is CancellationException) {
                    _isGlobalRefreshingFlow.value = false
                    throw throwable
                }
                if (isManual) {
                    refreshFeedbackFlow.tryEmit("同步失败: ${throwable.message ?: "请稍后重试"}")
                }
            }
            _isGlobalRefreshingFlow.value = false
        }
    }

    fun startTypeRefresh(
        context: Context,
        client: StudyHttpClient,
        taskType: StudyTaskType
    ) {
        val appContext = context.applicationContext
        if (globalRefreshJob?.isActive == true) {
            refreshFeedbackFlow.tryEmit("正在执行总刷新，已包含当前项目")
            return
        }
        if (subRefreshJobs[taskType]?.isActive == true) return
        _refreshingTypesFlow.value = _refreshingTypesFlow.value + taskType
        val cleanup = {
            _refreshingTypesFlow.value = _refreshingTypesFlow.value - taskType
            subRefreshJobs.remove(taskType)
        }
        subRefreshJobs[taskType] = refreshScope.launch {
            runCatching {
                refreshSingleTaskType(appContext, client, taskType)
            }.onSuccess { updated ->
                if (globalRefreshJob?.isActive != true) {
                    cachedSnapshotPuid = client.puid
                    _snapshotFlow.value = updated
                    refreshFeedbackFlow.tryEmit("刷新成功")
                }
            }.onFailure { throwable ->
                if (throwable is CancellationException) {
                    cleanup()
                    throw throwable
                }
                refreshFeedbackFlow.tryEmit("刷新失败: ${throwable.message ?: "请稍后重试"}")
            }
            cleanup()
        }
    }

    private suspend fun refreshSingleTaskType(
        context: Context,
        client: StudyHttpClient,
        taskType: StudyTaskType
    ): StudyOverviewSnapshot = withContext(Dispatchers.IO) {
        val hiddenConfig = HiddenCourseManager.configFlow.value
        val allCourses = fetchCourses(client)
        val activeCourses = if (hiddenConfig.isHideInStudyEnabled) {
            allCourses.filterNot {
                HiddenCourseManager.isCourseHidden(it.courseId, it.classId, hiddenConfig)
            }
        } else {
            allCourses
        }
        val refreshedTypeTasks = when (taskType) {
            StudyTaskType.HOMEWORK -> fetchAllHomeworks(client, allCourses)
            StudyTaskType.EXAM -> fetchAllExams(client, allCourses)
            StudyTaskType.QUIZ, StudyTaskType.DISCUSSION -> {
                val semaphore = Semaphore(2)
                coroutineScope {
                    activeCourses.mapIndexed { index, course ->
                        async {
                            semaphore.withPermit {
                                if (index > 0) {
                                    delay(160L)
                                }
                                runCatching {
                                    fetchCourseActivities(client, course)
                                }.onFailure {
                                    if (it is CancellationException) throw it
                                }.getOrDefault(emptyList())
                            }
                        }
                    }.awaitAll().flatten().filter { it.type == taskType }
                }
            }
        }.filterNot {
            HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
        }
        if (globalRefreshJob?.isActive == true) {
            throw CancellationException("Superseded by global refresh")
        }
        synchronized(snapshotMergeLock) {
            val baseSnapshot = _snapshotFlow.value?.takeIf { cachedSnapshotPuid == client.puid }
                ?: loadSnapshot(context, client.puid)
            val preservedOtherTasks = baseSnapshot?.tasks.orEmpty().filter { it.type != taskType }
            val mergedTasks = (preservedOtherTasks + refreshedTypeTasks).distinctBy { it.id }
            val mergedSnapshot = buildOverviewSnapshot(activeCourses.size, mergedTasks)
            saveSnapshot(context, client.puid, mergedSnapshot)
            mergedSnapshot
        }
    }

    suspend fun refreshLightTasks(
        context: Context,
        client: StudyHttpClient
    ): StudyOverviewSnapshot = withContext(Dispatchers.IO) {
        val hiddenConfig = HiddenCourseManager.configFlow.value
        val allCourses = getCoursesWithCache(client)
        val activeCourses = if (hiddenConfig.isHideInStudyEnabled) {
            allCourses.filterNot {
                HiddenCourseManager.isCourseHidden(it.courseId, it.classId, hiddenConfig)
            }
        } else {
            allCourses
        }
        val homeworks = runCatching {
            fetchAllHomeworks(client, allCourses)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList())
        val exams = runCatching {
            fetchAllExams(client, allCourses)
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(emptyList())
        val lightTasks = (homeworks + exams).filterNot {
            HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
        }
        val updatedSnapshot = synchronized(snapshotMergeLock) {
            val baseSnapshot = _snapshotFlow.value?.takeIf { cachedSnapshotPuid == client.puid }
                ?: loadSnapshot(context, client.puid)
            val preservedActivities = baseSnapshot?.tasks.orEmpty().filter {
                it.type == StudyTaskType.QUIZ || it.type == StudyTaskType.DISCUSSION
            }
            val mergedTasks = (preservedActivities + lightTasks).distinctBy { it.id }
            val mergedSnapshot = buildOverviewSnapshot(activeCourses.size, mergedTasks)
            saveSnapshot(context, client.puid, mergedSnapshot)
            mergedSnapshot
        }
        cachedSnapshotPuid = client.puid
        _snapshotFlow.value = updatedSnapshot
        lastLightRefreshAtMillis = System.currentTimeMillis()
        updatedSnapshot
    }

    private fun getCoursesWithCache(client: StudyHttpClient): List<StudyCourseInfo> {
        val now = System.currentTimeMillis()
        if (cachedCourses.isNotEmpty() && now - cachedCoursesAtMillis < COURSES_CACHE_TTL_MS) {
            return cachedCourses
        }
        return fetchCourses(client).also {
            cachedCourses = it
            cachedCoursesAtMillis = now
        }
    }

    fun triggerLightRefreshIfStale(
        context: Context,
        client: StudyHttpClient,
        minIntervalMs: Long = 180_000L
    ) {
        val now = System.currentTimeMillis()
        if (globalRefreshJob?.isActive == true || lightRefreshJob?.isActive == true) return
        if (now - lastLightRefreshAtMillis < minIntervalMs) return
        val appContext = context.applicationContext
        lightRefreshJob = refreshScope.launch {
            runCatching {
                refreshLightTasks(appContext, client)
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }

    suspend fun refreshSingleCourseActivities(
        context: Context,
        client: StudyHttpClient,
        courseId: Long,
        classId: Int,
        courseName: String
    ) {
        if (courseId <= 0L || classId <= 0) return
        val hiddenConfig = HiddenCourseManager.configFlow.value
        if (HiddenCourseManager.isStudyTaskHidden(courseId, classId, hiddenConfig)) return
        val key = courseId to classId
        val now = System.currentTimeMillis()
        val lastAt = singleCourseCooldownMap[key] ?: 0L
        if (now - lastAt < SINGLE_COURSE_COOLDOWN_MS) return
        singleCourseCooldownMap[key] = now
        val appContext = context.applicationContext
        withContext(Dispatchers.IO) {
            runCatching {
                val courseInfo = StudyCourseInfo(
                    courseId = courseId,
                    classId = classId,
                    cpi = "",
                    courseName = courseName.ifBlank { "课程活动" },
                    teacherName = ""
                )
                val latestActivities = fetchCourseActivities(client, courseInfo)
                val updatedSnapshot = synchronized(snapshotMergeLock) {
                    val baseSnapshot = _snapshotFlow.value?.takeIf { cachedSnapshotPuid == client.puid }
                        ?: loadSnapshot(appContext, client.puid)
                    val preserved = baseSnapshot?.tasks.orEmpty().filterNot { task ->
                        task.courseId == courseId &&
                            task.classId == classId &&
                            (task.type == StudyTaskType.QUIZ || task.type == StudyTaskType.DISCUSSION)
                    }
                    val mergedTasks = (latestActivities + preserved).distinctBy { it.id }
                    val snapshot = buildOverviewSnapshot(baseSnapshot?.courseCount ?: 0, mergedTasks)
                    saveSnapshot(appContext, client.puid, snapshot)
                    snapshot
                }
                cachedSnapshotPuid = client.puid
                _snapshotFlow.value = updatedSnapshot
            }.onFailure {
                if (it is CancellationException) throw it
            }
        }
    }

    fun sortTasksByDeadline(
        tasks: List<StudyTaskEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): List<StudyTaskEntity> {
        return tasks.sortedWith(
            compareBy<StudyTaskEntity> {
                when (it.status) {
                    StudyTaskStatus.PENDING -> 0
                    StudyTaskStatus.SUBMITTED -> 1
                    StudyTaskStatus.ENDED -> 2
                }
            }.thenComparator { a, b ->
                val aMillis = a.deadlineMillis ?: parseDeadlineMillis(a.deadlineText, nowMillis)
                val bMillis = b.deadlineMillis ?: parseDeadlineMillis(b.deadlineText, nowMillis)
                if (a.status == StudyTaskStatus.ENDED) {
                    (bMillis ?: Long.MIN_VALUE).compareTo(aMillis ?: Long.MIN_VALUE)
                } else {
                    (aMillis ?: Long.MAX_VALUE).compareTo(bMillis ?: Long.MAX_VALUE)
                }
            }
        )
    }

    private fun buildOverviewSnapshot(
        courseCount: Int,
        allTasks: List<StudyTaskEntity>
    ): StudyOverviewSnapshot {
        val sortedTasks = sortTasksByDeadline(allTasks)
        val homeworkList = sortedTasks.filter { it.type == StudyTaskType.HOMEWORK }
        val quizList = sortedTasks.filter { it.type == StudyTaskType.QUIZ }
        val discussionList = sortedTasks.filter { it.type == StudyTaskType.DISCUSSION }
        val examList = sortedTasks.filter { it.type == StudyTaskType.EXAM }
        return StudyOverviewSnapshot(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            courseCount = courseCount,
            pendingHomeworkCount = homeworkList.count { it.status == StudyTaskStatus.PENDING },
            submittedHomeworkCount = homeworkList.count { it.status == StudyTaskStatus.SUBMITTED },
            endedHomeworkCount = homeworkList.count { it.status == StudyTaskStatus.ENDED },
            ongoingQuizCount = quizList.count { it.status == StudyTaskStatus.PENDING },
            endedQuizCount = quizList.count { it.status == StudyTaskStatus.ENDED },
            ongoingDiscussionCount = discussionList.count { it.status == StudyTaskStatus.PENDING },
            endedDiscussionCount = discussionList.count { it.status == StudyTaskStatus.ENDED },
            pendingExamCount = examList.count { it.status == StudyTaskStatus.PENDING },
            submittedExamCount = examList.count { it.status == StudyTaskStatus.SUBMITTED },
            endedExamCount = examList.count { it.status == StudyTaskStatus.ENDED },
            tasks = sortedTasks,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    private fun fetchCourses(client: StudyHttpClient): List<StudyCourseInfo> {
        client.newCall(Request.Builder().get().url(URL_COURSE_LIST).build()).execute().use { response ->
            response.checkResponseThrowException()
            val jsonResult = JSONObject.parseObject(response.body.string())
            val channelList = jsonResult?.getJSONArray("channelList") ?: return emptyList()
            val result = mutableListOf<StudyCourseInfo>()
            for (i in channelList.indices) {
                val channel = channelList.getJSONObject(i)
                val content = channel.getJSONObject("content") ?: continue
                if (!content.containsKey("course") || !channel.containsKey("cataName")) continue
                val courseData = content.getJSONObject("course")?.getJSONArray("data") ?: continue
                if (courseData.isEmpty()) continue
                val courseObj = courseData.getJSONObject(0)
                val classId = content.getInteger("id") ?: continue
                val courseId = courseObj.getLong("id") ?: continue
                val cpi = channel.getString("cpi")
                    ?: content.getString("cpi")
                    ?: ""
                val courseName = courseObj.getString("name") ?: "未命名课程"
                val teacherName = courseObj.getString("teacherfactor") ?: ""
                result.add(
                    StudyCourseInfo(
                        courseId = courseId,
                        classId = classId,
                        cpi = cpi,
                        courseName = courseName,
                        teacherName = teacherName
                    )
                )
            }
            return result.distinctBy { it.courseId to it.classId }
        }
    }

    private fun fetchAllHomeworks(
        client: StudyHttpClient,
        courses: List<StudyCourseInfo>
    ): List<StudyTaskEntity> {
        val html = executeGet(client, URL_HOMEWORK_LIST) ?: return emptyList()
        val courseNameByClass = courses.associate { it.classId to it.courseName }
        val courseNameById = courses.associate { it.courseId to it.courseName }
        val courseCpiByClass = courses.associate { it.classId to it.cpi }
        val courseCpiById = courses.associate { it.courseId to it.cpi }
        val tasks = mutableListOf<StudyTaskEntity>()
        var index = 0
        for (match in liBlockRegex.findAll(html)) {
            val attrs = match.groupValues[1]
            val inner = match.groupValues[2]
            val rawUrl = dataAttrRegex.find(attrs)?.groupValues?.getOrNull(1) ?: continue
            if (!inner.contains("role=\"option\"") && !rawUrl.contains("work", ignoreCase = true)) {
                continue
            }
            val fullUrl = normalizeChaoxingUrl(rawUrl, "https://mooc1-api.chaoxing.com")
            val optionInner = inner.substringAfter("role=\"option\"", inner)
            val title = cleanHtmlText(pRegex.find(optionInner)?.groupValues?.getOrNull(1) ?: "")
            if (title.isBlank()) continue

            val spans = spanRegex.findAll(optionInner).toList()
            val frSpan = spans.firstOrNull {
                classAttrRegex.find(it.groupValues[1])?.groupValues?.getOrNull(1)?.contains("fr") == true
            }
            val nonFrSpans = spans.filter {
                it != frSpan && cleanHtmlText(it.groupValues[2]).isNotBlank()
            }
            val statusSpanAttrs = nonFrSpans.getOrNull(0)?.groupValues?.getOrNull(1) ?: ""
            val statusSpanClass = classAttrRegex.find(statusSpanAttrs)?.groupValues?.getOrNull(1) ?: ""
            val statusText = cleanHtmlText(nonFrSpans.getOrNull(0)?.groupValues?.getOrNull(2) ?: "")
            val parsedCourseName = cleanHtmlText(nonFrSpans.getOrNull(1)?.groupValues?.getOrNull(2) ?: "")
            val leftTime = cleanHtmlText(frSpan?.groupValues?.getOrNull(2) ?: "")

            val parsedUri = runCatching { fullUrl.toHttpUrl() }.getOrNull()
            val workId = parsedUri?.queryParameter("taskrefId")
                ?: parsedUri?.queryParameter("workId")
                ?: "${index}_${title.hashCode()}"
            val courseId = parsedUri?.queryParameter("courseId")?.toLongOrNull() ?: 0L
            val classId = parsedUri?.queryParameter("clazzId")?.toIntOrNull()
                ?: parsedUri?.queryParameter("classId")?.toIntOrNull()
                ?: 0
            val courseName = parsedCourseName
                .ifBlank { courseNameByClass[classId] ?: courseNameById[courseId] ?: "未知课程" }

            val isUncommittedClass = statusSpanClass.contains("status")
            val status = when {
                statusText.contains("已完成") ||
                    statusText.contains("已批阅") ||
                    statusText.contains("已过期") ||
                    statusText.contains("已结束") ||
                    statusText.contains("已截止") ||
                    leftTime.contains("已结束") ||
                    leftTime.contains("已过期") -> StudyTaskStatus.ENDED

                statusText.contains("待批阅") ||
                    statusText.contains("已提交") ||
                    statusText.contains("已交") -> StudyTaskStatus.SUBMITTED

                statusText.contains("未交") ||
                    statusText.contains("未提交") ||
                    statusText.contains("待交") ||
                    statusText.contains("待提交") ||
                    statusText.contains("重做") ||
                    statusText.contains("补交") ||
                    statusText.contains("未做") ||
                    statusText.contains("做作业") ||
                    isUncommittedClass -> StudyTaskStatus.PENDING

                leftTime.contains("剩余") || leftTime.contains("小时") || leftTime.contains("天") ->
                    StudyTaskStatus.PENDING

                else -> StudyTaskStatus.ENDED
            }

            val pcDetailUrl = if (courseId > 0L && classId > 0) {
                "https://mooc1.chaoxing.com/visit/stucoursemiddle?ismooc2=1&courseid=$courseId&clazzid=$classId&pageHeader=8"
            } else {
                fullUrl
            }
            val formattedDeadline = formatDurationText(leftTime.ifBlank { statusText })
            val parsedDeadlineMillis = parseDeadlineMillis(leftTime.ifBlank { formattedDeadline })

            tasks.add(
                StudyTaskEntity(
                    id = "hw_${classId}_$workId",
                    type = StudyTaskType.HOMEWORK,
                    status = status,
                    title = title,
                    courseName = courseName.ifBlank { "未知课程" },
                    courseId = courseId,
                    classId = classId,
                    cpi = courseCpiByClass[classId] ?: courseCpiById[courseId] ?: "",
                    statusLabel = statusText.ifBlank { defaultStatusLabel(status, StudyTaskType.HOMEWORK) },
                    deadlineText = formattedDeadline,
                    deadlineMillis = parsedDeadlineMillis,
                    detailUrl = pcDetailUrl
                )
            )
            index++
        }
        return tasks
    }

    private fun fetchAllExams(
        client: StudyHttpClient,
        courses: List<StudyCourseInfo>
    ): List<StudyTaskEntity> {
        val html = executeGet(client, URL_EXAM_LIST) ?: return emptyList()
        val courseNameByClass = courses.associate { it.classId to it.courseName }
        val courseNameById = courses.associate { it.courseId to it.courseName }
        val courseCpiByClass = courses.associate { it.classId to it.cpi }
        val courseCpiById = courses.associate { it.courseId to it.cpi }
        val exams = mutableListOf<StudyTaskEntity>()
        var index = 0
        for (match in liBlockRegex.findAll(html)) {
            val attrs = match.groupValues[1]
            val inner = match.groupValues[2]
            val rawUrl = dataAttrRegex.find(attrs)?.groupValues?.getOrNull(1) ?: continue
            if (!inner.contains("ks_state") && !inner.contains("<dt", ignoreCase = true)) {
                continue
            }
            val fullUrl = normalizeChaoxingUrl(rawUrl, "https://mooc1-api.chaoxing.com")
            val title = cleanHtmlText(dtRegex.find(inner)?.groupValues?.getOrNull(1) ?: "")
            if (title.isBlank()) continue
            val timeLeft = cleanHtmlText(ddRegex.find(inner)?.groupValues?.getOrNull(1) ?: "")
            val imgSrc = imgSrcRegex.find(inner)?.groupValues?.getOrNull(1) ?: ""
            val isExpired = imgSrc.contains("ks_02")

            val stateSpan = spanRegex.findAll(inner).firstOrNull {
                classAttrRegex.find(it.groupValues[1])?.groupValues?.getOrNull(1)?.contains("ks_state") == true
            }
            val statusText = cleanHtmlText(stateSpan?.groupValues?.getOrNull(2) ?: "")

            val status = when {
                statusText.contains("待批阅") || statusText.contains("已交") || statusText.contains("已提交") ->
                    StudyTaskStatus.SUBMITTED
                isExpired || statusText.contains("已完成") || statusText.contains("已结束") || statusText.contains("已过期") ->
                    StudyTaskStatus.ENDED
                else -> StudyTaskStatus.PENDING
            }

            val parsedUri = runCatching { fullUrl.toHttpUrl() }.getOrNull()
            val examId = parsedUri?.queryParameter("taskrefId")
                ?: parsedUri?.queryParameter("examId")
                ?: "${index}_${title.hashCode()}"
            val courseId = parsedUri?.queryParameter("courseId")?.toLongOrNull() ?: 0L
            val classId = parsedUri?.queryParameter("classId")?.toIntOrNull()
                ?: parsedUri?.queryParameter("clazzId")?.toIntOrNull()
                ?: 0
            val pcDetailUrl = if (courseId > 0L && classId > 0 && examId.all { it.isDigit() }) {
                "https://mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examnotes?courseId=$courseId&classId=$classId&examId=$examId"
            } else {
                fullUrl
            }
            val formattedDeadline = formatDurationText(timeLeft.ifBlank { statusText })
            val parsedDeadlineMillis = parseDeadlineMillis(timeLeft.ifBlank { formattedDeadline })

            exams.add(
                StudyTaskEntity(
                    id = "exam_${classId}_$examId",
                    type = StudyTaskType.EXAM,
                    status = status,
                    title = title,
                    courseName = courseNameByClass[classId]
                        ?: courseNameById[courseId]
                        ?: statusText.ifBlank { "考试" },
                    courseId = courseId,
                    classId = classId,
                    cpi = "",
                    statusLabel = statusText.ifBlank { defaultStatusLabel(status, StudyTaskType.EXAM) },
                    deadlineText = formattedDeadline,
                    deadlineMillis = parsedDeadlineMillis,
                    detailUrl = pcDetailUrl
                )
            )
            index++
        }
        return exams
    }

    private fun fetchCourseActivities(
        client: StudyHttpClient,
        course: StudyCourseInfo
    ): List<StudyTaskEntity> {
        val url = URL_ACTIVITY_LOAD.newBuilder()
            .addQueryParameter("courseId", course.courseId.toString())
            .addQueryParameter("classId", course.classId.toString())
            .build()
        client.newCall(Request.Builder().get().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val fullJson = JSONObject.parseObject(response.body.string()) ?: return emptyList()
            val activeList = fullJson.getJSONObject("data")?.getJSONArray("activeList") ?: return emptyList()
            val dateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            val result = mutableListOf<StudyTaskEntity>()
            for (i in activeList.indices) {
                val activity = activeList.getJSONObject(i)
                val type = activity.getInteger("type") ?: continue
                if (type != 42 && type != 23 && type != 14 && type != 5) continue
                val taskType = if (type == 5) StudyTaskType.DISCUSSION else StudyTaskType.QUIZ
                val activeId = activity.getLong("id") ?: continue
                val statusInt = activity.getInteger("status") ?: 2
                val isOngoing = statusInt == 1
                val startTime = activity.getLong("startTime") ?: 0L
                val endTime = activity.getLong("endTime") ?: 0L
                val defaultTitle = when (type) {
                    5 -> "主题讨论"
                    14 -> "问卷"
                    else -> "随堂练习"
                }
                val rawTitle = activity.getString("nameOne")?.takeIf { it.isNotBlank() } ?: defaultTitle
                val title = if (type == 14 && !rawTitle.contains("问卷")) "[问卷] $rawTitle" else rawTitle
                val timeText = when {
                    isOngoing && endTime > 0L -> formatRemainingMillis(endTime - System.currentTimeMillis())
                    isOngoing -> "进行中"
                    startTime > 0L -> dateFormat.format(Date(startTime))
                    else -> "已结束"
                }
                val detailUrl = when {
                    type == 5 || type == 14 -> "https://mobilelearn.chaoxing.com/widget/pcpick/stu/index?courseId=${course.courseId}&jclassId=${course.classId}#active_$activeId"
                    isOngoing -> "https://mobilelearn.chaoxing.com/page/quiz/stu/answerQuestion2?courseId=${course.courseId}&classId=${course.classId}&activeId=$activeId&fid=${client.configuredFid}&timetable=0"
                    else -> "https://mobilelearn.chaoxing.com/page/quiz/stu/quizStudentQuestion?activeId=$activeId&classId=${course.classId}&fid=${client.configuredFid}&courseId=${course.courseId}&returnType=0&viewType=1&timetable=0"
                }
                val idPrefix = when (type) {
                    5 -> "discuss"
                    14 -> "questionnaire"
                    else -> "quiz"
                }
                val resolvedDeadlineMillis = if (isOngoing) {
                    endTime.takeIf { it > 0L }
                } else {
                    endTime.takeIf { it > 0L } ?: startTime.takeIf { it > 0L }
                }
                result.add(
                    StudyTaskEntity(
                        id = "${idPrefix}_${course.classId}_$activeId",
                        type = taskType,
                        status = if (isOngoing) StudyTaskStatus.PENDING else StudyTaskStatus.ENDED,
                        title = title,
                        courseName = course.courseName,
                        courseId = course.courseId,
                        classId = course.classId,
                        cpi = course.cpi,
                        statusLabel = if (isOngoing) "进行中" else "已结束",
                        deadlineText = timeText,
                        deadlineMillis = resolvedDeadlineMillis,
                        detailUrl = detailUrl
                    )
                )
            }
            return result
        }
    }

    suspend fun resolveDirectTaskUrl(
        client: StudyHttpClient,
        task: StudyTaskEntity
    ): String = withContext(Dispatchers.IO) {
        if (task.type != StudyTaskType.HOMEWORK || task.courseId <= 0L || task.classId <= 0) {
            return@withContext task.detailUrl
        }
        runCatching {
            val cpi = task.cpi.ifBlank {
                fetchCourses(client).firstOrNull {
                    it.courseId == task.courseId && it.classId == task.classId
                }?.cpi.orEmpty()
            }
            val cacheKey = task.courseId to task.classId
            val middleUrl =
                "https://mooc1.chaoxing.com/visit/stucoursemiddle?ismooc2=1&courseid=${task.courseId}&clazzid=${task.classId}&pageHeader=8"
            val stuUrl =
                "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu?courseid=${task.courseId}&clazzid=${task.classId}&cpi=$cpi&ut=s"
            val cachedTokens = workEncCache[cacheKey]
            var finalStuUrl = stuUrl
            var stuenc = cachedTokens?.first.orEmpty()
            var workEnc = cachedTokens?.second.orEmpty()
            var directFrameSrc: String? = null

            if (workEnc.isEmpty() || stuenc.isEmpty()) {
                val middleResult = executeDesktopGetWithUrl(client, middleUrl)
                val middleFinalUrl = middleResult?.first.orEmpty()
                val middleHtml = middleResult?.second.orEmpty()
                if (middleFinalUrl.isNotEmpty()) {
                    finalStuUrl = middleFinalUrl
                }
                directFrameSrc = workFrameSrcRegex.find(middleHtml)?.groupValues?.getOrNull(1)?.let {
                    normalizeChaoxingUrl(it.replace("&amp;", "&"), "https://mooc1.chaoxing.com")
                }
                stuenc = runCatching {
                    middleFinalUrl.takeIf { it.startsWith("http") }?.toHttpUrl()?.queryParameter("enc").orEmpty()
                }.getOrDefault("")
                workEnc = workEncExactRegex.find(middleHtml)?.groupValues?.drop(1)
                    ?.firstOrNull { it.isNotEmpty() }
                    .orEmpty()
                if (workEnc.isEmpty()) {
                    val stuResult = executeDesktopGetWithUrl(client, stuUrl, referer = middleUrl)
                    val stuHtml = stuResult?.second.orEmpty()
                    if (stuenc.isEmpty()) {
                        stuenc = runCatching {
                            stuResult?.first?.takeIf { it.startsWith("http") }?.toHttpUrl()?.queryParameter("enc").orEmpty()
                        }.getOrDefault("")
                    }
                    workEnc = workEncExactRegex.find(stuHtml)?.groupValues?.drop(1)
                        ?.firstOrNull { it.isNotEmpty() }
                        .orEmpty()
                }
                if (stuenc.isNotEmpty() && workEnc.isNotEmpty()) {
                    workEncCache[cacheKey] = stuenc to workEnc
                }
            }
            if (directFrameSrc.isNullOrBlank() && workEnc.isEmpty()) return@withContext task.detailUrl

            val workListUrl = directFrameSrc ?: buildString {
                append("https://mooc1.chaoxing.com/mooc2/work/list")
                append("?courseId=${task.courseId}&classId=${task.classId}&cpi=$cpi&ut=s")
                if (stuenc.isNotEmpty()) append("&stuenc=$stuenc")
                append("&enc=$workEnc")
            }
            val workResult = executeDesktopGetWithUrl(client, workListUrl, referer = finalStuUrl)
                ?: executeDesktopGetWithUrl(
                    client,
                    "https://mooc2-ans.chaoxing.com/mooc2/work/list?courseId=${task.courseId}&classId=${task.classId}&cpi=$cpi&ut=s&stuenc=$stuenc&enc=$workEnc",
                    referer = finalStuUrl
                )
                ?: return@withContext task.detailUrl
            val workLandedUrl = workResult.first
            val workHtml = workResult.second
            if (workLandedUrl.contains("dowork", ignoreCase = true) || workLandedUrl.contains("/work/view", ignoreCase = true)) {
                return@withContext workLandedUrl
            }

            val workId = task.id.substringAfterLast("_", "")
            for (match in liBlockRegex.findAll(workHtml)) {
                val attrs = match.groupValues[1]
                val inner = match.groupValues[2]
                val fullLi = match.value
                val rawUrl = dataAttrRegex.find(attrs)?.groupValues?.getOrNull(1)
                    ?: dataAttrRegex.find(inner)?.groupValues?.getOrNull(1)
                    ?: hrefAttrRegex.find(inner)?.groupValues?.getOrNull(1)
                    ?: anyWorkUrlRegex.find(fullLi)?.value
                    ?: continue
                if (!rawUrl.contains("work", ignoreCase = true) && !rawUrl.contains("doHomeWork", ignoreCase = true)) continue
                val cleanText = cleanHtmlText(inner)
                val isMatchById = workId.isNotEmpty() && workId.all { it.isDigit() } && rawUrl.contains(workId)
                val isMatchByTitle = cleanText.contains(task.title)
                if (isMatchById || isMatchByTitle) {
                    return@withContext normalizeChaoxingUrl(rawUrl.replace("&amp;", "&"), "https://mooc1.chaoxing.com")
                }
            }
            task.detailUrl
        }.onFailure {
            if (it is CancellationException) throw it
        }.getOrDefault(task.detailUrl)
    }

    private fun executeDesktopGetWithUrl(
        client: StudyHttpClient,
        url: String,
        referer: String = "https://mooc2-ans.chaoxing.com/"
    ): Pair<String, String>? {
        val request = Request.Builder()
            .get()
            .url(url)
            .header("User-Agent", desktopUserAgent)
            .header("Referer", referer)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.request.url.toString() to response.body.string()
        }
    }

    private fun executeGet(client: StudyHttpClient, url: String): String? {
        val request = Request.Builder()
            .get()
            .url(url)
            .header("User-Agent", client.userAgent)
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@use null
            response.body.string()
        }
    }

    private fun formatRemainingMillis(diffMillis: Long): String {
        if (diffMillis <= 0L) return "已结束"
        val totalMinutes = diffMillis / 60_000L
        val totalHours = totalMinutes / 60L
        val remMinutes = totalMinutes % 60L
        return when {
            totalHours >= 24L -> {
                val days = totalHours / 24L
                val remHours = totalHours % 24L
                if (remHours > 0L) "${days}天${remHours}小时" else "${days}天"
            }
            totalHours > 0L -> {
                if (remMinutes > 0L) "${totalHours}小时${remMinutes}分钟" else "${totalHours}小时"
            }
            else -> "${remMinutes.coerceAtLeast(1L)}分钟"
        }
    }

    private fun formatDurationText(rawText: String): String {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return ""
        val hmMatch = hoursMinutesRegex.find(cleaned)
        if (hmMatch != null) {
            val hours = hmMatch.groupValues[1].toLongOrNull() ?: 0L
            val mins = hmMatch.groupValues[2].toLongOrNull() ?: 0L
            return when {
                hours >= 24L -> {
                    val days = hours / 24L
                    val remHours = hours % 24L
                    if (remHours > 0L) "${days}天${remHours}小时" else "${days}天"
                }
                hours > 0L -> {
                    if (mins > 0L) "${hours}小时${mins}分钟" else "${hours}小时"
                }
                else -> "${mins.coerceAtLeast(1L)}分钟"
            }
        }
        val minMatch = minutesOnlyRegex.find(cleaned)
        if (minMatch != null && !cleaned.contains("天")) {
            val mins = minMatch.groupValues[1].toLongOrNull() ?: 0L
            if (mins > 0L) return "${mins}分钟"
        }
        return cleaned
    }

    fun parseDeadlineMillis(
        rawText: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.contains("永久") || cleaned.contains("长期") || cleaned.contains("无限制")) {
            return null
        }
        daysHoursMinutesRegex.find(cleaned)?.let { match ->
            val days = match.groupValues[1].toLongOrNull() ?: 0L
            val hours = match.groupValues[2].toLongOrNull() ?: 0L
            val mins = match.groupValues[3].toLongOrNull() ?: 0L
            return nowMillis + days * 86_400_000L + hours * 3_600_000L + mins * 60_000L
        }
        hoursMinutesRegex.find(cleaned)?.let { match ->
            val hours = match.groupValues[1].toLongOrNull() ?: 0L
            val mins = match.groupValues[2].toLongOrNull() ?: 0L
            return nowMillis + hours * 3_600_000L + mins * 60_000L
        }
        minutesOnlyRegex.find(cleaned)?.let { match ->
            val mins = match.groupValues[1].toLongOrNull() ?: return@let
            return nowMillis + mins * 60_000L
        }
        fullDateRegex.find(cleaned)?.let { match ->
            val year = match.groupValues[1].toIntOrNull() ?: return@let
            val month = match.groupValues[2].toIntOrNull() ?: return@let
            val day = match.groupValues[3].toIntOrNull() ?: return@let
            val hour = match.groupValues[4].toIntOrNull() ?: 0
            val minute = match.groupValues[5].toIntOrNull() ?: 0
            val parsed = runCatching {
                java.util.Calendar.getInstance().apply {
                    set(year, month - 1, day, hour, minute, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }.timeInMillis
            }.getOrNull()
            if (parsed != null) return parsed
        }
        shortDateRegex.find(cleaned)?.let { match ->
            val month = match.groupValues[1].toIntOrNull() ?: return@let
            val day = match.groupValues[2].toIntOrNull() ?: return@let
            val hour = match.groupValues[3].toIntOrNull() ?: 0
            val minute = match.groupValues[4].toIntOrNull() ?: 0
            val parsed = runCatching {
                val cal = java.util.Calendar.getInstance()
                val year = cal.get(java.util.Calendar.YEAR)
                cal.set(year, month - 1, day, hour, minute, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.timeInMillis
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun normalizeChaoxingUrl(rawUrl: String, defaultOrigin: String): String {
        return when {
            rawUrl.startsWith("http://") || rawUrl.startsWith("https://") -> rawUrl
            rawUrl.startsWith("//") -> "https:$rawUrl"
            rawUrl.startsWith("/") -> "$defaultOrigin$rawUrl"
            else -> "$defaultOrigin/$rawUrl"
        }
    }

    private fun defaultStatusLabel(status: StudyTaskStatus, type: StudyTaskType): String {
        return when (status) {
            StudyTaskStatus.PENDING -> when (type) {
                StudyTaskType.HOMEWORK -> "待交"
                StudyTaskType.QUIZ -> "进行中"
                StudyTaskType.DISCUSSION -> "进行中"
                StudyTaskType.EXAM -> "待考"
            }
            StudyTaskStatus.SUBMITTED -> "已交"
            StudyTaskStatus.ENDED -> "已结束"
        }
    }

    private fun cleanHtmlText(raw: String): String {
        return raw
            .replace(htmlTagRegex, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(whitespaceRegex, " ")
            .trim()
    }
}




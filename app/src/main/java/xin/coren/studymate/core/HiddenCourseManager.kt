package xin.coren.studymate.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class HiddenCourseItem(
    val courseId: Long,
    val classId: Int,
    val courseName: String,
    val teacherName: String = ""
)

@Serializable
data class HiddenCoursesConfig(
    val isHideInStudyEnabled: Boolean = true,
    val isFirstHideNoticeShown: Boolean = false,
    val hiddenCourses: List<HiddenCourseItem> = emptyList()
)

object HiddenCourseManager {
    private const val FILE_NAME = "hidden_courses_config.json"

    private val jsonCodec = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _configFlow = MutableStateFlow(HiddenCoursesConfig())
    val configFlow: StateFlow<HiddenCoursesConfig> = _configFlow.asStateFlow()

    fun init(context: Context) {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            _configFlow.value = HiddenCoursesConfig()
            return
        }
        val decoded = runCatching {
            jsonCodec.decodeFromString<HiddenCoursesConfig>(file.readText())
        }.getOrDefault(HiddenCoursesConfig())
        _configFlow.value = decoded
    }

    private fun save(context: Context, config: HiddenCoursesConfig) {
        _configFlow.value = config
        runCatching {
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(jsonCodec.encodeToString(config))
        }
    }

    fun isCourseHidden(
        courseId: Long,
        classId: Int = -1,
        config: HiddenCoursesConfig = _configFlow.value
    ): Boolean {
        return config.hiddenCourses.any { item ->
            (courseId > 0L && item.courseId == courseId) || (classId > 0 && item.classId == classId)
        }
    }

    fun isStudyTaskHidden(
        courseId: Long,
        classId: Int,
        config: HiddenCoursesConfig = _configFlow.value
    ): Boolean {
        if (!config.isHideInStudyEnabled) return false
        return isCourseHidden(courseId, classId, config)
    }

    fun hideCourses(
        context: Context,
        items: List<HiddenCourseItem>,
        isMarkNoticeShown: Boolean = true
    ) {
        val current = _configFlow.value
        val merged = (current.hiddenCourses + items)
            .distinctBy { if (it.courseId > 0L) "c_${it.courseId}" else "cl_${it.classId}_${it.courseName}" }
        save(
            context,
            current.copy(
                isFirstHideNoticeShown = current.isFirstHideNoticeShown || isMarkNoticeShown,
                hiddenCourses = merged
            )
        )
    }

    fun unhideCourse(context: Context, courseId: Long) {
        val current = _configFlow.value
        save(
            context,
            current.copy(
                hiddenCourses = current.hiddenCourses.filterNot { it.courseId == courseId }
            )
        )
    }

    fun unhideAll(context: Context) {
        val current = _configFlow.value
        save(context, current.copy(hiddenCourses = emptyList()))
    }

    fun setHideInStudyEnabled(context: Context, isEnabled: Boolean) {
        val current = _configFlow.value
        save(context, current.copy(isHideInStudyEnabled = isEnabled))
    }
}

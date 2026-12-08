package xin.coren.studymate.data.model

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

@Keep
@Serializable
enum class StudyTaskType {
    HOMEWORK,
    QUIZ,
    DISCUSSION,
    EXAM
}

@Keep
@Serializable
enum class StudyTaskStatus {
    PENDING,
    SUBMITTED,
    ENDED
}

@Serializable
data class StudyCourseInfo(
    val courseId: Long,
    val classId: Int,
    val cpi: String,
    val courseName: String,
    val teacherName: String
)

@Serializable
data class StudyTaskEntity(
    val id: String,
    val type: StudyTaskType,
    val status: StudyTaskStatus,
    val title: String,
    val courseName: String,
    val courseId: Long,
    val classId: Int,
    val cpi: String,
    val statusLabel: String,
    val deadlineText: String,
    val deadlineMillis: Long? = null,
    val scoreText: String? = null,
    val detailUrl: String
)

@Serializable
data class StudyOverviewSnapshot(
    val schemaVersion: Int = 0,
    val courseCount: Int = 0,
    val pendingHomeworkCount: Int = 0,
    val submittedHomeworkCount: Int = 0,
    val endedHomeworkCount: Int = 0,
    val ongoingQuizCount: Int = 0,
    val endedQuizCount: Int = 0,
    val ongoingDiscussionCount: Int = 0,
    val endedDiscussionCount: Int = 0,
    val pendingExamCount: Int = 0,
    val submittedExamCount: Int = 0,
    val endedExamCount: Int = 0,
    val tasks: List<StudyTaskEntity> = emptyList(),
    val updatedAtMillis: Long = 0L
)

@Serializable
data class StudySyncConfigEntity(
    val isDailyAutoSyncEnabled: Boolean = true,
    val syncHour: Int = 8,
    val syncTimes: List<String> = emptyList()
) {
    fun resolvedSyncTimes(): List<String> {
        val normalized = syncTimes.mapNotNull { raw ->
            val parts = raw.trim().split(":")
            if (parts.size != 2) return@mapNotNull null
            val h = parts[0].toIntOrNull() ?: return@mapNotNull null
            val m = parts[1].toIntOrNull() ?: return@mapNotNull null
            if (h !in 0..23 || m !in 0..59) return@mapNotNull null
            "%02d:%02d".format(h, m)
        }.distinct().sorted()
        return if (normalized.isNotEmpty()) normalized else listOf("%02d:00".format(syncHour.coerceIn(0, 23)))
    }
}

@Serializable
data class SavedCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAt: Long = Long.MAX_VALUE,
    val isSecure: Boolean = false,
    val isHttpOnly: Boolean = false,
    val isHostOnly: Boolean = false
)

@Serializable
data class StudyUserSession(
    val phoneNumber: String,
    val password: String = "",
    val puid: Int,
    val name: String,
    val schoolName: String = "",
    val fid: Int = 0,
    val cookies: List<SavedCookie> = emptyList(),
    val lastLoginMillis: Long = System.currentTimeMillis()
)

@Serializable
data class StudyAccountStore(
    val activePhone: String = "",
    val accounts: List<StudyUserSession> = emptyList()
)

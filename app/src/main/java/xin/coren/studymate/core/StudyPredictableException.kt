package xin.coren.studymate.core

import android.content.Context
import android.widget.Toast
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.compositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import okhttp3.Response

class StudyPredictableException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

inline fun requirePredictable(value: Boolean, lazyMessage: () -> Any) {
    if (!value) {
        throw StudyPredictableException(lazyMessage().toString())
    }
}

inline fun checkPredictable(value: Boolean, lazyMessage: () -> Any) {
    if (!value) {
        throw StudyPredictableException(lazyMessage().toString())
    }
}

fun Response.checkResponseThrowException(): Response {
    if (!isSuccessful) {
        throw StudyPredictableException("网络请求失败 (${code})")
    }
    return this
}

val LocalSnackbarHostState = compositionLocalOf<SnackbarHostState> {
    error("SnackbarHostState is not provided")
}

fun SnackbarHostState.displaySnackbar(message: String, scope: CoroutineScope) {
    scope.launch {
        currentSnackbarData?.dismiss()
        showSnackbar(message)
    }
}

fun Throwable.toastReport(context: Context, prefix: String? = null) {
    val msg = this.message?.takeIf { it.isNotBlank() } ?: "未知错误"
    val full = if (prefix.isNullOrBlank()) msg else "$prefix: $msg"
    Toast.makeText(context.applicationContext, full, Toast.LENGTH_SHORT).show()
}

package xin.coren.studymate.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xin.coren.studymate.BuildConfig
import xin.coren.studymate.core.GithubReleaseInfo
import xin.coren.studymate.core.GithubReleaseUpdater
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar
import xin.coren.studymate.ui.theme.LocalIosColors

@Composable
fun GithubUpdateCard() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val iosColors = LocalIosColors.current

    var isChecking by remember { mutableStateOf(false) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var availableRelease by remember { mutableStateOf<GithubReleaseInfo?>(null) }
    var statusText by remember { mutableStateOf("当前版本 v${BuildConfig.VERSION_NAME}") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "应用更新",
                    color = iosColors.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = statusText,
                    color = iosColors.secondaryLabel,
                    fontSize = 12.sp
                )
            }
            if (isChecking) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = iosColors.primary
                )
            } else {
                Button(
                    onClick = {
                        val pendingRelease = availableRelease
                        if (pendingRelease != null && !isDownloading) {
                            coroutineScope.launch {
                                isDownloading = true
                                downloadProgress = 0f
                                runCatching {
                                    GithubReleaseUpdater.downloadAndInstallApk(
                                        context = context,
                                        release = pendingRelease,
                                        onProgress = { progress -> downloadProgress = progress }
                                    )
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    snackbarHostState.displaySnackbar(
                                        err.message ?: "下载更新失败",
                                        coroutineScope
                                    )
                                }
                                isDownloading = false
                            }
                        } else if (!isDownloading) {
                            coroutineScope.launch {
                                isChecking = true
                                val found = runCatching {
                                    GithubReleaseUpdater.checkLatestRelease()
                                }.getOrNull()
                                isChecking = false
                                if (found != null) {
                                    availableRelease = found
                                    statusText = "发现新版本 ${found.tagName}"
                                } else {
                                    statusText = "已是最新版本 v${BuildConfig.VERSION_NAME}"
                                    snackbarHostState.displaySnackbar("当前已是最新版本", coroutineScope)
                                }
                            }
                        }
                    },
                    enabled = !isDownloading,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = iosColors.primary,
                        contentColor = Color.White
                    )
                ) {
                    Text(
                        text = if (availableRelease != null) "下载更新" else "检查更新",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        val release = availableRelease
        if (release != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = release.changelog,
                color = iosColors.secondaryLabel,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }

        if (isDownloading) {
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { downloadProgress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                color = iosColors.primary,
                trackColor = iosColors.tertiaryFill
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "正在下载 ${(downloadProgress * 100).toInt()}%...",
                color = iosColors.secondaryLabel,
                fontSize = 11.sp
            )
        }
    }
}

package xin.coren.studymate.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import xin.coren.studymate.core.GithubReleaseInfo
import xin.coren.studymate.core.GithubReleaseUpdater
import xin.coren.studymate.ui.theme.LocalIosColors

@Composable
fun StartupUpdateDialog(
    release: GithubReleaseInfo,
    onDismissRequest: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val iosColors = LocalIosColors.current

    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismissRequest() },
        shape = RoundedCornerShape(16.dp),
        containerColor = iosColors.card,
        title = {
            Text(
                text = "发现新版本 ${release.tagName}",
                color = iosColors.label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = release.changelog,
                    color = iosColors.secondaryLabel,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                if (isDownloading) {
                    Spacer(modifier = Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = iosColors.primary,
                        trackColor = iosColors.tertiaryFill
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "正在下载安装包 ${(progress * 100).toInt()}%",
                        color = iosColors.secondaryLabel,
                        fontSize = 12.sp
                    )
                }
                if (!errorMessage.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = errorMessage.orEmpty(),
                        color = iosColors.red,
                        fontSize = 12.sp
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isDownloading,
                onClick = {
                    coroutineScope.launch {
                        isDownloading = true
                        errorMessage = null
                        progress = 0f
                        runCatching {
                            GithubReleaseUpdater.downloadAndInstallApk(
                                context = context,
                                release = release,
                                onProgress = { value -> progress = value }
                            )
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            errorMessage = err.message ?: "下载安装包失败"
                        }
                        isDownloading = false
                    }
                }
            ) {
                Text(
                    text = if (isDownloading) "下载中..." else "立即更新",
                    color = iosColors.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isDownloading,
                onClick = onDismissRequest
            ) {
                Text(
                    text = "稍后提醒",
                    color = iosColors.secondaryLabel
                )
            }
        }
    )
}

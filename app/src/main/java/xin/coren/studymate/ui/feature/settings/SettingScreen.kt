package xin.coren.studymate.ui.feature.settings

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import xin.coren.studymate.BuildConfig
import xin.coren.studymate.R
import xin.coren.studymate.core.HiddenCourseManager
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.auth.StudySessionStore
import xin.coren.studymate.ui.components.GithubUpdateCard
import xin.coren.studymate.ui.components.IosBadge
import xin.coren.studymate.ui.components.IosDivider
import xin.coren.studymate.ui.components.IosGroupedRow
import xin.coren.studymate.ui.components.IosGroupedSection
import xin.coren.studymate.ui.components.IosLargeTitleHeader
import xin.coren.studymate.ui.components.IosSegmentedControl
import xin.coren.studymate.ui.components.IosSwitch
import xin.coren.studymate.ui.components.StudyAlertDialog
import xin.coren.studymate.ui.feature.study.AiConfigDialog
import xin.coren.studymate.ui.theme.AppThemeManager
import xin.coren.studymate.ui.theme.AppThemeMode
import xin.coren.studymate.ui.theme.LocalIosColors

@Serializable
object SettingGraphDestination

@Serializable
object SettingHomeDestination

@Composable
fun SettingScreen(
    onLogoutToLogin: () -> Unit,
    onAddOrSwitchAccount: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val iosColors = LocalIosColors.current

    val client = StudyHttpClient.instance
    val accountStore by StudySessionStore.storeFlow.collectAsState()
    val hiddenConfig by HiddenCourseManager.configFlow.collectAsState()

    var isAiConfigVisible by remember { mutableStateOf(false) }
    var isLogoutConfirmVisible by remember { mutableStateOf(false) }

    if (isAiConfigVisible) {
        AiConfigDialog(onDismissRequest = { isAiConfigVisible = false })
    }

    if (isLogoutConfirmVisible) {
        StudyAlertDialog(
            title = "退出当前账号",
            message = "确定要退出当前登录的学习通账号吗？",
            confirmText = "退出登录",
            onDismissRequest = { isLogoutConfirmVisible = false },
            onConfirm = {
                isLogoutConfirmVisible = false
                StudyHttpClient.logout(context)
                onLogoutToLogin()
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        IosLargeTitleHeader(title = "设置")

        IosGroupedSection(header = "当前账号") {
            val user = client?.userEntity
            IosGroupedRow(
                title = user?.name ?: "未登录",
                subtitle = if (user != null) {
                    "${user.phoneNumber}${if (user.schoolName.isNotBlank()) " · ${user.schoolName}" else ""}"
                } else {
                    "点击登录账号"
                },
                value = if (user != null) "已登录" else null,
                onClick = if (user == null) onAddOrSwitchAccount else null
            )
            if (accountStore.accounts.size > 1) {
                accountStore.accounts.filter { it.phoneNumber != user?.phoneNumber }.forEach { other ->
                    IosDivider()
                    IosGroupedRow(
                        title = "切换至 ${other.name}",
                        subtitle = other.phoneNumber,
                        onClick = {
                            coroutineScope.launch {
                                runCatching {
                                    StudyHttpClient.switchAccount(context, other)
                                }.onSuccess {
                                    snackbarHostState.displaySnackbar(
                                        "已切换账号至 ${other.name}",
                                        coroutineScope
                                    )
                                }.onFailure { err ->
                                    if (err is CancellationException) throw err
                                    snackbarHostState.displaySnackbar(
                                        err.message ?: "切换失败",
                                        coroutineScope
                                    )
                                }
                            }
                        }
                    )
                }
            }
            IosDivider()
            IosGroupedRow(
                title = "添加或切换其他账号",
                onClick = onAddOrSwitchAccount
            )
            if (user != null) {
                IosDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { isLogoutConfirmVisible = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "退出当前账号",
                        color = iosColors.red,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        IosGroupedSection(header = "AI 答题助手") {
            IosGroupedRow(
                title = "AI 通道与模型设置",
                subtitle = "配置云端后付费通道、自备 API Key、联网搜索与识图",
                onClick = { isAiConfigVisible = true }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        IosGroupedSection(header = "课程显示管理") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "学习模块同步隐藏",
                        color = iosColors.label,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "已隐藏 ${hiddenConfig.hiddenCourses.size} 门课程",
                        color = iosColors.secondaryLabel,
                        fontSize = 12.sp
                    )
                }
                IosSwitch(
                    isChecked = hiddenConfig.isHideInStudyEnabled,
                    onCheckedChange = { enabled ->
                        HiddenCourseManager.setHideInStudyEnabled(context, enabled)
                    }
                )
            }
            if (hiddenConfig.hiddenCourses.isNotEmpty()) {
                hiddenConfig.hiddenCourses.forEach { item ->
                    IosDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.courseName,
                                color = iosColors.label,
                                fontSize = 14.sp
                            )
                            if (item.teacherName.isNotBlank()) {
                                Text(
                                    text = item.teacherName,
                                    color = iosColors.secondaryLabel,
                                    fontSize = 12.sp
                                )
                            }
                        }
                        TextButton(onClick = {
                            HiddenCourseManager.unhideCourse(context, item.courseId)
                        }) {
                            Text("恢复显示", color = iosColors.primary, fontSize = 13.sp)
                        }
                    }
                }
                IosDivider()
                IosGroupedRow(
                    title = "恢复全部隐藏课程",
                    onClick = { HiddenCourseManager.unhideAll(context) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        IosGroupedSection(header = "外观") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = "主题模式",
                    color = iosColors.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(10.dp))
                val modes = AppThemeMode.entries
                IosSegmentedControl(
                    items = modes.map { it.displayName },
                    selectedIndex = modes.indexOf(AppThemeManager.currentThemeMode).coerceAtLeast(0),
                    onSelectedIndexChange = { idx -> AppThemeManager.setThemeMode(context, modes[idx]) }
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        IosGroupedSection(header = "版本与更新") {
            GithubUpdateCard()
        }

        Spacer(modifier = Modifier.height(16.dp))

        IosGroupedSection(header = "关于学伴") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_app_logo),
                    contentDescription = "学伴",
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "学伴 StudyMate v${BuildConfig.VERSION_NAME}",
                        color = iosColors.label,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "包名：${BuildConfig.APPLICATION_ID} · MIT License",
                        color = iosColors.secondaryLabel,
                        fontSize = 12.sp
                    )
                }
            }
            IosDivider()
            IosGroupedRow(
                title = "GitHub 开源仓库",
                subtitle = "https://github.com/${BuildConfig.GITHUB_REPO}",
                onClick = {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        "https://github.com/${BuildConfig.GITHUB_REPO}".toUri()
                    )
                    context.startActivity(intent)
                }
            )
            IosDivider()
            IosGroupedRow(
                title = "非官方声明",
                subtitle = "独立开源学习辅助工具，与超星学习通官方无任何隶属或合作关系"
            )
        }

        Spacer(modifier = Modifier.height(32.dp))
    }
}

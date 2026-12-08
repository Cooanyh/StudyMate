package xin.coren.studymate.ui.feature.study

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import xin.coren.studymate.R
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.study.StudyTaskHelper
import xin.coren.studymate.core.HiddenCourseManager
import xin.coren.studymate.ui.feature.study.AiConfigDialog
import xin.coren.studymate.ui.components.StudyAlertDialog
import xin.coren.studymate.data.model.StudyTaskEntity
import xin.coren.studymate.data.model.StudyOverviewSnapshot
import xin.coren.studymate.data.model.StudySyncConfigEntity
import xin.coren.studymate.data.model.StudyTaskStatus
import xin.coren.studymate.data.model.StudyTaskType
import xin.coren.studymate.ui.components.IosBadge
import xin.coren.studymate.ui.components.IosDivider
import xin.coren.studymate.ui.components.IosGroupedRow
import xin.coren.studymate.ui.components.IosGroupedSection
import xin.coren.studymate.ui.components.IosLargeTitleHeader
import xin.coren.studymate.ui.components.IosSwitch
import xin.coren.studymate.ui.components.IosTextField
import xin.coren.studymate.ui.theme.LocalIosColors
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Serializable
object StudyGraphDestination

@Serializable
object StudyHomeDestination

@Composable
fun StudyScreen(
    onOpenTaskList: (StudyTaskType) -> Unit,
    onOpenWebView: (title: String, url: String) -> Unit,
    onOpenRandomQuiz: () -> Unit
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val snackbarHostState = LocalSnackbarHostState.current
    val coroutineScope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val iosColors = LocalIosColors.current
    val client = StudyHttpClient.instance

    val sharedSnapshot by StudyTaskHelper.snapshotFlow.collectAsState()
    val hiddenConfig by HiddenCourseManager.configFlow.collectAsState()
    val isGlobalRefreshing by StudyTaskHelper.isGlobalRefreshingFlow.collectAsState()
    val refreshingTypes by StudyTaskHelper.refreshingTypesFlow.collectAsState()
    val isRefreshing = isGlobalRefreshing || refreshingTypes.isNotEmpty()
    val snapshot = sharedSnapshot

    var isAiConfigDialogVisible by remember { mutableStateOf(false) }
    var isSyncConfigDialogVisible by remember { mutableStateOf(false) }
    var syncConfig by remember { mutableStateOf(StudySyncConfigEntity()) }
    var resolvingTaskId by remember { mutableStateOf<String?>(null) }

    if (isAiConfigDialogVisible) {
        AiConfigDialog(onDismissRequest = { isAiConfigDialogVisible = false })
    }

    if (isSyncConfigDialogVisible) {
        StudySyncConfigDialog(
            initial = syncConfig,
            onDismissRequest = { isSyncConfigDialogVisible = false },
            onSave = { updated ->
                syncConfig = updated
                StudyTaskHelper.saveSyncConfig(context, updated)
                snackbarHostState.displaySnackbar("已更新自动同步设置", coroutineScope)
            }
        )
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            StudyTaskHelper.refreshFeedbackFlow.collect { msg ->
                snackbarHostState.displaySnackbar(msg, coroutineScope)
            }
        }
    }

    LaunchedEffect(client?.puid) {
        val loadedConfig = withContext(Dispatchers.IO) {
            StudyTaskHelper.loadSyncConfig(context)
        }
        syncConfig = loadedConfig
        if (client != null) {
            val loaded = withContext(Dispatchers.IO) {
                StudyTaskHelper.ensureSnapshotLoaded(context, client.puid)
            }
            if (StudyTaskHelper.isAutoSyncDue(loaded, loadedConfig)) {
                StudyTaskHelper.startGlobalRefresh(context, client, isManual = false)
            } else {
                StudyTaskHelper.triggerLightRefreshIfStale(context, client, minIntervalMs = 120_000L)
            }
        }
    }

    val currentSnapshot = snapshot ?: StudyOverviewSnapshot()
    val visibleTasks = remember(currentSnapshot.tasks, hiddenConfig) {
        if (!hiddenConfig.isHideInStudyEnabled) {
            currentSnapshot.tasks
        } else {
            currentSnapshot.tasks.filterNot {
                HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
            }
        }
    }
    val taskCounts = remember(visibleTasks) {
        var pHw = 0
        var sHw = 0
        var oQuiz = 0
        var eQuiz = 0
        var oDisc = 0
        var eDisc = 0
        var pExam = 0
        var sExam = 0
        visibleTasks.forEach { task ->
            when (task.type) {
                StudyTaskType.HOMEWORK -> when (task.status) {
                    StudyTaskStatus.PENDING -> pHw++
                    StudyTaskStatus.SUBMITTED -> sHw++
                    StudyTaskStatus.ENDED -> Unit
                }
                StudyTaskType.QUIZ -> when (task.status) {
                    StudyTaskStatus.PENDING -> oQuiz++
                    StudyTaskStatus.ENDED -> eQuiz++
                    StudyTaskStatus.SUBMITTED -> Unit
                }
                StudyTaskType.DISCUSSION -> when (task.status) {
                    StudyTaskStatus.PENDING -> oDisc++
                    StudyTaskStatus.ENDED -> eDisc++
                    StudyTaskStatus.SUBMITTED -> Unit
                }
                StudyTaskType.EXAM -> when (task.status) {
                    StudyTaskStatus.PENDING -> pExam++
                    StudyTaskStatus.SUBMITTED -> sExam++
                    StudyTaskStatus.ENDED -> Unit
                }
            }
        }
        listOf(pHw, sHw, oQuiz, eQuiz, oDisc, eDisc, pExam, sExam)
    }
    val pendingHomeworkCount = taskCounts[0]
    val submittedHomeworkCount = taskCounts[1]
    val ongoingQuizCount = taskCounts[2]
    val endedQuizCount = taskCounts[3]
    val ongoingDiscussionCount = taskCounts[4]
    val endedDiscussionCount = taskCounts[5]
    val pendingExamCount = taskCounts[6]
    val submittedExamCount = taskCounts[7]
    val resolvedSyncTimes = remember(syncConfig) { syncConfig.resolvedSyncTimes() }
    val syncScheduleText = remember(syncConfig, resolvedSyncTimes) {
        if (syncConfig.isDailyAutoSyncEnabled) {
            "定时 ${resolvedSyncTimes.joinToString("、")}"
        } else {
            "仅手动同步"
        }
    }
    val updateSubtitle = remember(currentSnapshot.updatedAtMillis, isRefreshing, syncScheduleText) {
        when {
            isRefreshing -> "正在同步学习任务..."
            currentSnapshot.updatedAtMillis > 0L -> {
                val formatter = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                "上次同步 ${formatter.format(Date(currentSnapshot.updatedAtMillis))} · $syncScheduleText"
            }
            else -> "点击右上角刷新同步"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        IosLargeTitleHeader(
            title = "学习",
            subtitle = updateSubtitle,
            modifier = Modifier.padding(top = 6.dp),
            actions = {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(iosColors.primary.copy(alpha = 0.14f))
                        .clickable {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            isAiConfigDialogVisible = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sparkles),
                        contentDescription = "AI 设置",
                        tint = iosColors.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "AI",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = iosColors.primary
                    )
                }
                IconButton(
                    onClick = {
                        if (client == null) return@IconButton
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        StudyTaskHelper.startGlobalRefresh(context, client, isManual = true)
                    },
                    enabled = !isGlobalRefreshing
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = iosColors.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh_rounded),
                            contentDescription = "刷新",
                            tint = iosColors.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        )

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(iosColors.card)
                    .padding(vertical = 14.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StudyStatItem(
                    count = currentSnapshot.courseCount,
                    label = "课程",
                    accentColor = iosColors.label,
                    modifier = Modifier.weight(1f)
                )
                StudyStatItem(
                    count = pendingHomeworkCount,
                    label = "待交作业",
                    accentColor = iosColors.primary,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            onOpenTaskList(StudyTaskType.HOMEWORK)
                        }
                )
                StudyStatItem(
                    count = ongoingQuizCount,
                    label = "随堂进行",
                    accentColor = iosColors.green,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            onOpenTaskList(StudyTaskType.QUIZ)
                        }
                )
                StudyStatItem(
                    count = pendingExamCount,
                    label = "待考考试",
                    accentColor = iosColors.orange,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            onOpenTaskList(StudyTaskType.EXAM)
                        }
                )
            }

            IosGroupedSection(header = "任务分类") {
                IosGroupedRow(
                    title = "作业",
                    subtitle = "$pendingHomeworkCount 份待交 · $submittedHomeworkCount 份已交",
                    leadingIcon = R.drawable.ic_clipboard_check,
                    leadingIconContainerColor = iosColors.primary,
                    isShowChevron = true,
                    trailingContent = {
                        if (pendingHomeworkCount > 0) {
                            IosBadge(
                                text = "$pendingHomeworkCount",
                                color = iosColors.primary
                            )
                        }
                    },
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onOpenTaskList(StudyTaskType.HOMEWORK)
                    }
                )
                IosDivider(startIndent = 58.dp)
                IosGroupedRow(
                    title = "随堂",
                    subtitle = "$ongoingQuizCount 个进行中 · $endedQuizCount 个已结束",
                    leadingIcon = R.drawable.ic_list_checks,
                    leadingIconContainerColor = iosColors.green,
                    isShowChevron = true,
                    trailingContent = {
                        if (ongoingQuizCount > 0) {
                            IosBadge(
                                text = "$ongoingQuizCount",
                                color = iosColors.green
                            )
                        }
                    },
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onOpenTaskList(StudyTaskType.QUIZ)
                    }
                )
                IosDivider(startIndent = 58.dp)
                IosGroupedRow(
                    title = "主题讨论",
                    subtitle = "$ongoingDiscussionCount 个进行中 · $endedDiscussionCount 个已结束",
                    leadingIcon = R.drawable.ic_mail,
                    leadingIconContainerColor = iosColors.tealAccent,
                    isShowChevron = true,
                    trailingContent = {
                        if (ongoingDiscussionCount > 0) {
                            IosBadge(
                                text = "$ongoingDiscussionCount",
                                color = iosColors.tealAccent
                            )
                        }
                    },
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onOpenTaskList(StudyTaskType.DISCUSSION)
                    }
                )
                IosDivider(startIndent = 58.dp)
                IosGroupedRow(
                    title = "考试",
                    subtitle = "$pendingExamCount 场待考 · $submittedExamCount 场已交",
                    leadingIcon = R.drawable.ic_edit,
                    leadingIconContainerColor = iosColors.orange,
                    isShowChevron = true,
                    trailingContent = {
                        if (pendingExamCount > 0) {
                            IosBadge(
                                text = "$pendingExamCount",
                                color = iosColors.orange
                            )
                        }
                    },
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onOpenTaskList(StudyTaskType.EXAM)
                    }
                )
                IosDivider(startIndent = 58.dp)
                IosGroupedRow(
                    title = "定时同步设置",
                    subtitle = if (syncConfig.isDailyAutoSyncEnabled) {
                        "已开启 · ${resolvedSyncTimes.joinToString("、")}"
                    } else {
                        "已关闭 · 仅手动刷新"
                    },
                    leadingIcon = R.drawable.ic_clock_fading,
                    leadingIconContainerColor = iosColors.secondaryLabel,
                    isShowChevron = true,
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        isSyncConfigDialogVisible = true
                    }
                )
            }

            IosGroupedSection(header = "扩展学习") {
                IosGroupedRow(
                    title = "RandomQuiz · 刷题与专注",
                    subtitle = "云端题库刷题 · 错题重练 · 3D 专注空间",
                    leadingIcon = R.drawable.ic_sparkles,
                    leadingIconContainerColor = iosColors.tealAccent,
                    isShowChevron = true,
                    onClick = {
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        onOpenRandomQuiz()
                    }
                )
            }

            val pendingHighlights = remember(visibleTasks) {
                StudyTaskHelper.sortTasksByDeadline(
                    visibleTasks.filter { it.status == StudyTaskStatus.PENDING }
                ).take(6)
            }
            if (pendingHighlights.isNotEmpty()) {
                IosGroupedSection(header = "近期优先处理") {
                    pendingHighlights.forEachIndexed { index, task ->
                        if (index > 0) {
                            IosDivider(startIndent = 16.dp)
                        }
                        StudyHighlightRow(
                            task = task,
                            isResolving = resolvingTaskId == task.id,
                            onClick = {
                                if (resolvingTaskId != null) return@StudyHighlightRow
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                if (client != null && task.type == StudyTaskType.HOMEWORK) {
                                    resolvingTaskId = task.id
                                    coroutineScope.launch {
                                        val directUrl = StudyTaskHelper.resolveDirectTaskUrl(client, task)
                                        resolvingTaskId = null
                                        onOpenWebView(task.title, directUrl)
                                    }
                                } else {
                                    onOpenWebView(task.title, task.detailUrl)
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun StudyStatItem(
    count: Int,
    label: String,
    accentColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    val iosColors = LocalIosColors.current
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = count.toString(),
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = accentColor
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            color = iosColors.secondaryLabel,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StudyHighlightRow(
    task: StudyTaskEntity,
    isResolving: Boolean,
    onClick: () -> Unit
) {
    val iosColors = LocalIosColors.current
    val (typeLabel, badgeColor) = when (task.type) {
        StudyTaskType.HOMEWORK -> "作业" to iosColors.primary
        StudyTaskType.QUIZ -> "随堂" to iosColors.green
        StudyTaskType.DISCUSSION -> "讨论" to iosColors.tealAccent
        StudyTaskType.EXAM -> "考试" to iosColors.orange
    }
    IosGroupedRow(
        title = task.title,
        subtitle = "${task.courseName} · ${task.deadlineText}",
        titleMaxLines = 1,
        subtitleMaxLines = 1,
        isShowChevron = !isResolving,
        trailingContent = {
            if (isResolving) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = iosColors.primary
                )
            } else {
                IosBadge(
                    text = typeLabel,
                    color = badgeColor
                )
            }
        },
        onClick = onClick
    )
}

@Composable
private fun StudySyncConfigDialog(
    initial: StudySyncConfigEntity,
    onDismissRequest: () -> Unit,
    onSave: (StudySyncConfigEntity) -> Unit
) {
    val iosColors = LocalIosColors.current
    val hapticFeedback = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    var isEnabled by remember { mutableStateOf(initial.isDailyAutoSyncEnabled) }
    var selectedTimes by remember { mutableStateOf(initial.resolvedSyncTimes().toSet()) }
    var customHourText by remember { mutableStateOf("") }
    var customMinuteText by remember { mutableStateOf("00") }
    val presetTimes = remember { listOf("07:00", "08:00", "12:00", "18:00", "21:00", "22:00") }
    val displayTimes = remember(selectedTimes, presetTimes) {
        (presetTimes + selectedTimes).distinct().sorted()
    }

    StudyAlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text("定时同步设置", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        },
        text = { dialogSnackbarHost ->
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "每日定时自动同步",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = iosColors.label
                        )
                        Text(
                            text = "支持多选与自定义时间点",
                            fontSize = 11.sp,
                            color = iosColors.secondaryLabel
                        )
                    }
                    IosSwitch(
                        isChecked = isEnabled,
                        onCheckedChange = {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                            isEnabled = it
                        }
                    )
                }
                if (isEnabled) {
                    Text(
                        text = "同步时间（可多选，已选 ${selectedTimes.size} 个）",
                        fontSize = 12.sp,
                        color = iosColors.secondaryLabel
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        displayTimes.forEach { timeStr ->
                            val isSelected = selectedTimes.contains(timeStr)
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSelected) iosColors.primary else iosColors.tertiaryFill)
                                    .clickable {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        if (isSelected) {
                                            if (selectedTimes.size > 1) {
                                                selectedTimes = selectedTimes - timeStr
                                            }
                                        } else {
                                            selectedTimes = selectedTimes + timeStr
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = timeStr,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isSelected) Color.White else iosColors.label
                                )
                            }
                        }
                    }
                    Text(
                        text = "添加自定义时间（24小时制）",
                        fontSize = 12.sp,
                        color = iosColors.secondaryLabel
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IosTextField(
                            value = customHourText,
                            onValueChange = { raw ->
                                if (raw.length <= 2 && raw.all { it.isDigit() }) {
                                    customHourText = raw
                                }
                            },
                            placeholder = "时(0-23)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = ":",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = iosColors.label
                        )
                        IosTextField(
                            value = customMinuteText,
                            onValueChange = { raw ->
                                if (raw.length <= 2 && raw.all { it.isDigit() }) {
                                    customMinuteText = raw
                                }
                            },
                            placeholder = "分(0-59)",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                val h = customHourText.toIntOrNull()
                                val m = customMinuteText.ifBlank { "0" }.toIntOrNull()
                                if (h == null || h !in 0..23 || m == null || m !in 0..59) {
                                    dialogSnackbarHost.displaySnackbar(
                                        "请输入有效时间（小时 0-23，分钟 0-59）",
                                        coroutineScope
                                    )
                                } else {
                                    val formatted = "%02d:%02d".format(h, m)
                                    selectedTimes = selectedTimes + formatted
                                    customHourText = ""
                                    customMinuteText = "00"
                                }
                            }
                        ) {
                            Text("添加", fontSize = 13.sp)
                        }
                    }
                }
            }
        },
        dismissButton = {
            OutlinedButton(onClick = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                onDismissRequest()
            }) {
                Text("取消")
            }
        },
        confirmButton = {
            Button(onClick = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                val sorted = selectedTimes.toList().sorted().ifEmpty { listOf("08:00") }
                val firstHour = sorted.first().substringBefore(":").toIntOrNull() ?: 8
                onSave(
                    StudySyncConfigEntity(
                        isDailyAutoSyncEnabled = isEnabled,
                        syncHour = firstHour,
                        syncTimes = sorted
                    )
                )
                onDismissRequest()
            }) {
                Text("保存")
            }
        }
    )
}


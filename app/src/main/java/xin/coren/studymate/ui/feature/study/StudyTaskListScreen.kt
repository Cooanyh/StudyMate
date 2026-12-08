package xin.coren.studymate.ui.feature.study

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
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
import xin.coren.studymate.data.model.StudyOverviewSnapshot
import xin.coren.studymate.data.model.StudyTaskStatus
import xin.coren.studymate.data.model.StudyTaskType
import xin.coren.studymate.ui.components.IosBadge
import xin.coren.studymate.ui.components.IosDivider
import xin.coren.studymate.ui.components.IosGroupedRow
import xin.coren.studymate.ui.components.IosNavigationBar
import xin.coren.studymate.ui.components.IosSearchField
import xin.coren.studymate.ui.components.IosSegmentedControl
import xin.coren.studymate.ui.theme.LocalIosColors
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar

@Serializable
data class StudyTaskListDestination(
    val taskType: StudyTaskType
)

@Composable
fun StudyTaskListScreen(
    taskType: StudyTaskType,
    onBack: () -> Unit,
    onOpenWebView: (title: String, url: String) -> Unit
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
    val isRefreshing = isGlobalRefreshing || taskType in refreshingTypes
    val snapshot = sharedSnapshot ?: StudyOverviewSnapshot()

    LaunchedEffect(client?.puid) {
        if (sharedSnapshot == null && client != null) {
            withContext(Dispatchers.IO) {
                StudyTaskHelper.ensureSnapshotLoaded(context, client.puid)
            }
        }
    }

    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            StudyTaskHelper.refreshFeedbackFlow.collect { msg ->
                snackbarHostState.displaySnackbar(msg, coroutineScope)
            }
        }
    }

    var resolvingTaskId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedSegment by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    val pageTitle = when (taskType) {
        StudyTaskType.HOMEWORK -> "作业"
        StudyTaskType.QUIZ -> "随堂练习"
        StudyTaskType.DISCUSSION -> "主题讨论"
        StudyTaskType.EXAM -> "考试"
    }

    val typeTasks = remember(snapshot, taskType, hiddenConfig) {
        snapshot.tasks.filter {
            it.type == taskType && !HiddenCourseManager.isStudyTaskHidden(it.courseId, it.classId, hiddenConfig)
        }
    }

    val tasksByStatus = remember(typeTasks) {
        typeTasks.groupBy { it.status }
    }

    val segments = remember(taskType, tasksByStatus) {
        val pendingCount = tasksByStatus[StudyTaskStatus.PENDING].orEmpty().size
        val submittedCount = tasksByStatus[StudyTaskStatus.SUBMITTED].orEmpty().size
        val endedCount = tasksByStatus[StudyTaskStatus.ENDED].orEmpty().size
        when (taskType) {
            StudyTaskType.HOMEWORK -> listOf(
                "待交 $pendingCount",
                "已交 $submittedCount",
                "已结束 $endedCount"
            )
            StudyTaskType.QUIZ, StudyTaskType.DISCUSSION -> listOf(
                "进行中 $pendingCount",
                "已结束 $endedCount"
            )
            StudyTaskType.EXAM -> listOf(
                "待考 $pendingCount",
                "已交 $submittedCount",
                "已结束 $endedCount"
            )
        }
    }

    val targetStatus = remember(taskType, selectedSegment) {
        when (taskType) {
            StudyTaskType.QUIZ, StudyTaskType.DISCUSSION ->
                if (selectedSegment == 0) StudyTaskStatus.PENDING else StudyTaskStatus.ENDED
            else -> when (selectedSegment) {
                0 -> StudyTaskStatus.PENDING
                1 -> StudyTaskStatus.SUBMITTED
                else -> StudyTaskStatus.ENDED
            }
        }
    }

    LaunchedEffect(selectedSegment) {
        listState.scrollToItem(0)
    }

    val filteredTasks = remember(tasksByStatus, targetStatus, searchQuery) {
        val statusTasks = StudyTaskHelper.sortTasksByDeadline(tasksByStatus[targetStatus].orEmpty())
        val query = searchQuery.trim()
        if (query.isEmpty()) {
            statusTasks
        } else {
            statusTasks.filter { task ->
                task.title.contains(query, ignoreCase = true) ||
                    task.courseName.contains(query, ignoreCase = true)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
    ) {
        IosNavigationBar(
            title = pageTitle,
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = {
                        if (client == null || isRefreshing) return@IconButton
                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                        StudyTaskHelper.startTypeRefresh(context, client, taskType)
                    },
                    enabled = !isRefreshing
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = iosColors.primary
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh_rounded),
                            contentDescription = "刷新",
                            tint = iosColors.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IosSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                placeholder = "搜索${pageTitle}或课程名称"
            )
            IosSegmentedControl(
                items = segments,
                selectedIndex = selectedSegment.coerceIn(0, segments.lastIndex),
                onSelectedIndexChange = {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                    selectedSegment = it
                }
            )
        }

        if (filteredTasks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isBlank()) "当前分类暂无${pageTitle}" else "未找到匹配的${pageTitle}",
                    color = iosColors.secondaryLabel,
                    fontSize = 15.sp
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp)
            ) {
                itemsIndexed(
                    items = filteredTasks,
                    key = { _, task -> task.id },
                    contentType = { _, _ -> "study_task_row" }
                ) { index, task ->
                    val itemShape = when {
                        filteredTasks.size == 1 -> RoundedCornerShape(12.dp)
                        index == 0 -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
                        index == filteredTasks.lastIndex -> RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
                        else -> RectangleShape
                    }
                    val badgeColor = when (task.status) {
                        StudyTaskStatus.PENDING -> when (task.type) {
                            StudyTaskType.HOMEWORK -> iosColors.primary
                            StudyTaskType.QUIZ -> iosColors.green
                            StudyTaskType.DISCUSSION -> iosColors.tealAccent
                            StudyTaskType.EXAM -> iosColors.orange
                        }
                        StudyTaskStatus.SUBMITTED -> iosColors.green
                        StudyTaskStatus.ENDED -> iosColors.secondaryLabel
                    }
                    val isResolving = resolvingTaskId == task.id
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(itemShape)
                            .background(iosColors.card)
                    ) {
                        if (index > 0) {
                            IosDivider(startIndent = 16.dp)
                        }
                        IosGroupedRow(
                            title = task.title,
                            subtitle = task.courseName,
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
                                        text = task.deadlineText.ifBlank { task.statusLabel },
                                        color = badgeColor
                                    )
                                }
                            },
                            onClick = {
                                if (resolvingTaskId != null) return@IosGroupedRow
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
                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}


package xin.coren.studymate.ui.feature.study

import xin.coren.studymate.ui.components.StudyAlertDialog
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import xin.coren.studymate.data.ai.AiChannelMode
import xin.coren.studymate.data.ai.AiConfigEntity
import xin.coren.studymate.data.ai.AiProviderPreset
import xin.coren.studymate.data.ai.AiSearchMode
import xin.coren.studymate.data.ai.StudyAiHelper
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.ai.CloudStatusInfo
import xin.coren.studymate.ui.components.IosBadge
import xin.coren.studymate.ui.components.IosDivider
import xin.coren.studymate.ui.components.IosPrimaryButton
import xin.coren.studymate.ui.components.IosSegmentedControl
import xin.coren.studymate.ui.components.IosSwitch
import xin.coren.studymate.ui.components.IosTextField
import xin.coren.studymate.ui.theme.LocalIosColors
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar

@Composable
fun AiConfigDialog(
    onDismissRequest: () -> Unit,
    onSaved: (AiConfigEntity) -> Unit = {}
) {
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val iosColors = LocalIosColors.current
    val coroutineScope = rememberCoroutineScope()
    val contentHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp.coerceIn(360.dp, 500.dp)

    val initial = remember { StudyAiHelper.loadConfig(context) }
    val isInitialSignatureMatched = remember {
        initial.verifiedModelSignature.isNotBlank() &&
            initial.verifiedModelSignature == StudyAiHelper.buildModelSignature(
                initial.baseUrl,
                initial.model
            )
    }
    var channelMode by remember {
        mutableStateOf(
            if (initial.apiKey.isBlank()) AiChannelMode.CLOUD else initial.channelMode
        )
    }
    var isOfficialSearchEnabled by remember {
        mutableStateOf(initial.searchMode != AiSearchMode.LOCAL_FREE && initial.searchMode != AiSearchMode.OFF)
    }
    var isSearchCompletelyOff by remember {
        mutableStateOf(initial.searchMode == AiSearchMode.OFF)
    }
    val resolvedSearchMode = when {
        isSearchCompletelyOff -> AiSearchMode.OFF
        isOfficialSearchEnabled -> AiSearchMode.DEEPSEEK_OFFICIAL
        else -> AiSearchMode.LOCAL_FREE
    }
    var cloudBaseUrl by remember { mutableStateOf(initial.cloudBaseUrl) }

    var selectedPreset by remember { mutableStateOf(initial.presetName) }
    var baseUrl by remember { mutableStateOf(initial.baseUrl) }
    var apiKey by remember { mutableStateOf(initial.apiKey) }
    var model by remember { mutableStateOf(initial.model) }
    var verifiedModelSignature by remember {
        mutableStateOf(if (isInitialSignatureMatched) initial.verifiedModelSignature else "")
    }
    var isWebSearchVerified by remember { mutableStateOf(initial.isWebSearchVerified) }
    var isVisionVerified by remember {
        mutableStateOf(initial.isVisionVerified && isInitialSignatureMatched)
    }
    var isVisionEnabled by remember { mutableStateOf(initial.isVisionEnabled) }

    var isTestingAll by remember { mutableStateOf(false) }
    var isTestingVision by remember { mutableStateOf(false) }
    var connectionTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var webSearchTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var visionTestResult by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    val activeClient = StudyHttpClient.instance
    val currentPuid = activeClient?.puid ?: 0
    val currentUserName = activeClient?.name.orEmpty()
    val deviceIdShort = remember { StudyAiHelper.getStableDeviceId(context).take(8) }
    var cloudStatus by remember { mutableStateOf<CloudStatusInfo?>(null) }
    var cloudStatusError by remember { mutableStateOf<String?>(null) }
    var isLoadingCloudStatus by remember { mutableStateOf(false) }
    var isBindingDevice by remember { mutableStateOf(false) }
    var isApplyingAccess by remember { mutableStateOf(false) }

    fun refreshCloudStatus() {
        if (currentPuid <= 0) {
            cloudStatus = null
            cloudStatusError = "请先登录学习通账号"
            return
        }
        isLoadingCloudStatus = true
        cloudStatusError = null
        val snapshotConfig = AiConfigEntity(cloudBaseUrl = cloudBaseUrl)
        coroutineScope.launch {
            StudyAiHelper.fetchCloudStatus(context, snapshotConfig, currentPuid)
                .onSuccess {
                    cloudStatus = it
                    cloudStatusError = null
                }
                .onFailure {
                    cloudStatus = null
                    cloudStatusError = it.message ?: "获取云端状态失败"
                }
            isLoadingCloudStatus = false
        }
    }

    LaunchedEffect(channelMode, currentPuid) {
        if (channelMode == AiChannelMode.CLOUD) {
            refreshCloudStatus()
        }
    }

    fun syncSignatureAfterConfigChange(newBaseUrl: String, newModel: String) {
        val currentSig = StudyAiHelper.buildModelSignature(newBaseUrl, newModel)
        if (currentSig != verifiedModelSignature) {
            verifiedModelSignature = ""
            isVisionVerified = false
            connectionTestResult = null
            visionTestResult = null
        }
    }

    StudyAlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                "AI 答题设置",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = { dialogSnackbarHost ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(contentHeight)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                IosSegmentedControl(
                    items = listOf("云端通道", "自定义 Key"),
                    selectedIndex = if (channelMode == AiChannelMode.CLOUD) 0 else 1,
                    onSelectedIndexChange = { idx ->
                        channelMode = if (idx == 0) AiChannelMode.CLOUD else AiChannelMode.BYOK
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (channelMode == AiChannelMode.CLOUD) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(iosColors.tertiaryFill)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = if (activeClient != null) activeClient.name else "未登录学习通账号",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = iosColors.label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (currentPuid > 0) "PUID: $currentPuid · 设备 $deviceIdShort" else "请先登录学习通账号",
                                    fontSize = 11.sp,
                                    color = iosColors.secondaryLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            val badgePair = when {
                                isLoadingCloudStatus -> "同步中" to iosColors.secondaryLabel
                                cloudStatus?.authState == "BOUND" -> "已绑定" to iosColors.green
                                cloudStatus?.authState == "PENDING_BIND" -> "待绑定" to iosColors.orange
                                cloudStatus?.authState == "DEVICE_MISMATCH" -> "设备冲突" to iosColors.red
                                cloudStatus?.authState == "SUSPENDED" -> "已停用" to iosColors.red
                                cloudStatus?.latestApplicationStatus == "PENDING" -> "待审核" to iosColors.orange
                                cloudStatus?.latestApplicationStatus == "REJECTED" -> "已拒绝" to iosColors.red
                                cloudStatus != null -> "未开通" to iosColors.red
                                else -> "后付费" to iosColors.primary
                            }
                            IosBadge(text = badgePair.first, color = badgePair.second)
                        }

                        if (isLoadingCloudStatus && cloudStatus == null) {
                            CloudStatusSkeletonMetrics()
                        } else if (cloudStatusError != null && cloudStatus == null) {
                            Text(
                                text = cloudStatusError.orEmpty(),
                                fontSize = 12.sp,
                                color = iosColors.red
                            )
                        } else {
                            cloudStatus?.let { st ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(iosColors.card)
                                            .padding(horizontal = 8.dp, vertical = 8.dp)
                                    ) {
                                        Text("本月 Token", fontSize = 10.sp, color = iosColors.secondaryLabel)
                                        Text(
                                            text = "${st.monthlyUsage.totalTokens}",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = iosColors.label,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "含 ${st.monthlyUsage.imageCount} 图",
                                            fontSize = 10.sp,
                                            color = iosColors.secondaryLabel
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(iosColors.card)
                                            .padding(horizontal = 8.dp, vertical = 8.dp)
                                    ) {
                                        Text("官方搜索", fontSize = 10.sp, color = iosColors.secondaryLabel)
                                        Text(
                                            text = "${st.monthlyUsage.searchCount} 次",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = iosColors.label,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "本地免费不计",
                                            fontSize = 10.sp,
                                            color = iosColors.secondaryLabel
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(iosColors.card)
                                            .padding(horizontal = 8.dp, vertical = 8.dp)
                                    ) {
                                        Text("预估花费", fontSize = 10.sp, color = iosColors.secondaryLabel)
                                        Text(
                                            text = StudyAiHelper.formatYuanFromLi(st.monthlyUsage.costLi),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = iosColors.primary,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = "限 ${StudyAiHelper.formatYuanFromLi(st.creditLimitLi)}",
                                            fontSize = 10.sp,
                                            color = iosColors.secondaryLabel
                                        )
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${st.pricing.deepseekModel} · 仅后付费（预付费暂不支持）",
                                        fontSize = 11.sp,
                                        color = iosColors.secondaryLabel,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "刷新",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = iosColors.primary,
                                        modifier = Modifier.clickable(enabled = !isLoadingCloudStatus) {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            refreshCloudStatus()
                                        }
                                    )
                                }

                                if (st.authState == "NOT_AUTHORIZED") {
                                    val remainingToday = (2 - st.todayApplyCount).coerceAtLeast(0)
                                    IosPrimaryButton(
                                        text = when {
                                            isApplyingAccess -> "正在提交申请..."
                                            remainingToday <= 0 -> "今日申请次数已达上限 (2/2)"
                                            st.latestApplicationStatus == "PENDING" -> "已提交待审核 · 再次申请 (余${remainingToday}次)"
                                            else -> "申请开通云端后付费 (余${remainingToday}次/天)"
                                        },
                                        isEnabled = !isApplyingAccess && remainingToday > 0 && currentPuid > 0,
                                        onClick = {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            isApplyingAccess = true
                                            coroutineScope.launch {
                                                StudyAiHelper.submitCloudApplication(
                                                    context = context,
                                                    config = AiConfigEntity(cloudBaseUrl = cloudBaseUrl),
                                                    puid = currentPuid,
                                                    name = currentUserName
                                                ).onSuccess { msg ->
                                                    dialogSnackbarHost.displaySnackbar(msg, coroutineScope)
                                                    refreshCloudStatus()
                                                }.onFailure { err ->
                                                    dialogSnackbarHost.displaySnackbar(
                                                        err.message ?: "提交申请失败",
                                                        coroutineScope
                                                    )
                                                }
                                                isApplyingAccess = false
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else if (st.authState == "PENDING_BIND") {
                                    IosPrimaryButton(
                                        text = if (isBindingDevice) "正在绑定本机..." else "立即绑定本机设备",
                                        isEnabled = !isBindingDevice,
                                        onClick = {
                                            hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                            isBindingDevice = true
                                            coroutineScope.launch {
                                                StudyAiHelper.bindCloudDevice(
                                                    context,
                                                    AiConfigEntity(cloudBaseUrl = cloudBaseUrl),
                                                    currentPuid
                                                ).onSuccess { bound ->
                                                    cloudStatus = bound
                                                    dialogSnackbarHost.displaySnackbar("本机绑定成功", coroutineScope)
                                                }.onFailure { err ->
                                                    dialogSnackbarHost.displaySnackbar(
                                                        err.message ?: "绑定失败",
                                                        coroutineScope
                                                    )
                                                }
                                                isBindingDevice = false
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        "选择预设或填写兼容 OpenAI 的接口，Key 仅保存在本地设备。",
                        fontSize = 12.sp,
                        color = iosColors.secondaryLabel
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AiProviderPreset.entries.forEach { preset ->
                            val isSelected = selectedPreset == preset.displayName
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (isSelected) iosColors.primary else iosColors.tertiaryFill
                                    )
                                    .clickable {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                        selectedPreset = preset.displayName
                                        if (preset != AiProviderPreset.CUSTOM) {
                                            baseUrl = preset.baseUrl
                                            model = preset.defaultModel
                                            syncSignatureAfterConfigChange(preset.baseUrl, preset.defaultModel)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = preset.displayName,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (isSelected) Color.White else iosColors.label
                                )
                            }
                        }
                    }

                    Text("接口地址", fontSize = 12.sp, color = iosColors.secondaryLabel)
                    IosTextField(
                        value = baseUrl,
                        onValueChange = {
                            baseUrl = it
                            syncSignatureAfterConfigChange(it, model)
                        },
                        placeholder = "https://api.deepseek.com/v1"
                    )
                    Text("API Key", fontSize = 12.sp, color = iosColors.secondaryLabel)
                    IosTextField(
                        value = apiKey,
                        onValueChange = {
                            apiKey = it
                            verifiedModelSignature = ""
                            isVisionVerified = false
                            connectionTestResult = null
                            visionTestResult = null
                        },
                        placeholder = "sk-...",
                        visualTransformation = PasswordVisualTransformation()
                    )
                    Text("模型名称", fontSize = 12.sp, color = iosColors.secondaryLabel)
                    IosTextField(
                        value = model,
                        onValueChange = {
                            model = it
                            syncSignatureAfterConfigChange(baseUrl, it)
                        },
                        placeholder = "例如 deepseek-chat / gpt-4o-mini"
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(iosColors.tertiaryFill)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "DeepSeek 联网搜索",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = iosColors.label
                            )
                            Text(
                                text = when {
                                    isSearchCompletelyOff -> "已关闭联网搜索，点击切换恢复"
                                    isOfficialSearchEnabled -> "使用 DeepSeek 官方搜索，失败自动回退免费本地"
                                    else -> "使用手机免费本地抓取（360 / Bing / 百科）"
                                },
                                fontSize = 11.sp,
                                color = iosColors.secondaryLabel
                            )
                        }
                        IosSwitch(
                            isChecked = !isSearchCompletelyOff && isOfficialSearchEnabled,
                            onCheckedChange = { checked ->
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                isSearchCompletelyOff = false
                                isOfficialSearchEnabled = checked
                            }
                        )
                    }

                    IosDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                text = "题目图片识别（识图）",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = iosColors.label
                            )
                            Text(
                                text = when {
                                    channelMode == AiChannelMode.CLOUD -> "含图题目自动上传推理，图片 Token 计入总花费"
                                    isTestingVision -> "正在向当前模型发送测试图片..."
                                    isVisionVerified -> "已通过识图测试，含图题目将自动附带图片"
                                    else -> "开启后含图题目将附带图片推理"
                                },
                                fontSize = 11.sp,
                                color = if (isTestingVision) iosColors.primary else iosColors.secondaryLabel
                            )
                        }
                        IosSwitch(
                            isChecked = isVisionEnabled,
                            isEnabled = !isTestingVision && !isTestingAll,
                            onCheckedChange = { checked ->
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                if (channelMode == AiChannelMode.CLOUD || !checked || isVisionVerified) {
                                    isVisionEnabled = checked
                                } else {
                                    isVisionEnabled = false
                                    val snapshotSig = StudyAiHelper.buildModelSignature(baseUrl, model)
                                    val snapshotConfig = AiConfigEntity(
                                        presetName = selectedPreset,
                                        baseUrl = baseUrl,
                                        apiKey = apiKey,
                                        model = model
                                    )
                                    isTestingVision = true
                                    coroutineScope.launch {
                                        StudyAiHelper.testVision(snapshotConfig)
                                            .onSuccess { msg ->
                                                if (StudyAiHelper.buildModelSignature(baseUrl, model) == snapshotSig) {
                                                    isVisionVerified = true
                                                    verifiedModelSignature = snapshotSig
                                                    isVisionEnabled = true
                                                }
                                                visionTestResult = true to msg
                                                dialogSnackbarHost.displaySnackbar(
                                                    "图片识图测试通过，已开启",
                                                    coroutineScope
                                                )
                                            }
                                            .onFailure { err ->
                                                if (StudyAiHelper.buildModelSignature(baseUrl, model) == snapshotSig) {
                                                    isVisionVerified = false
                                                    isVisionEnabled = false
                                                }
                                                val errMsg = err.message ?: "图片识图测试失败"
                                                visionTestResult = false to errMsg
                                                dialogSnackbarHost.displaySnackbar(
                                                    "必须先通过识图测试才能开启：$errMsg",
                                                    coroutineScope
                                                )
                                            }
                                        isTestingVision = false
                                    }
                                }
                            }
                        )
                    }
                }

                if (channelMode == AiChannelMode.BYOK) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            enabled = !isTestingAll && !isTestingVision,
                            onClick = {
                                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                                isTestingAll = true
                                connectionTestResult = null
                                webSearchTestResult = null
                                visionTestResult = null
                                val snapshotSig = StudyAiHelper.buildModelSignature(baseUrl, model)
                                val snapshotConfig = AiConfigEntity(
                                    presetName = selectedPreset,
                                    baseUrl = baseUrl,
                                    apiKey = apiKey,
                                    model = model,
                                    searchMode = resolvedSearchMode
                                )
                                coroutineScope.launch {
                                    val connJob = launch {
                                        StudyAiHelper.testConnection(snapshotConfig)
                                            .onSuccess { connectionTestResult = true to it }
                                            .onFailure {
                                                connectionTestResult = false to (it.message ?: "连接失败")
                                            }
                                    }
                                    val webJob = launch {
                                        StudyAiHelper.testWebSearch(snapshotConfig)
                                            .onSuccess {
                                                isWebSearchVerified = true
                                                webSearchTestResult = true to it
                                            }
                                            .onFailure {
                                                isWebSearchVerified = false
                                                webSearchTestResult = false to (it.message ?: "联网搜索失败")
                                            }
                                    }
                                    val visionJob = launch {
                                        StudyAiHelper.testVision(snapshotConfig)
                                            .onSuccess {
                                                if (StudyAiHelper.buildModelSignature(baseUrl, model) == snapshotSig) {
                                                    isVisionVerified = true
                                                    verifiedModelSignature = snapshotSig
                                                }
                                                visionTestResult = true to it
                                            }
                                            .onFailure {
                                                if (StudyAiHelper.buildModelSignature(baseUrl, model) == snapshotSig) {
                                                    isVisionVerified = false
                                                    isVisionEnabled = false
                                                }
                                                visionTestResult = false to (it.message ?: "识图测试失败")
                                            }
                                    }
                                    connJob.join()
                                    webJob.join()
                                    visionJob.join()
                                    isTestingAll = false
                                }
                            }
                        ) {
                            if (isTestingAll) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("正在测试全部能力...", fontSize = 13.sp)
                            } else {
                                Text("测试全部能力", fontSize = 13.sp)
                            }
                        }

                        connectionTestResult?.let { (isOk, msg) ->
                            Text(
                                text = "基础连接：$msg",
                                fontSize = 12.sp,
                                color = if (isOk) iosColors.green else iosColors.red
                            )
                        }
                        webSearchTestResult?.let { (isOk, msg) ->
                            Text(
                                text = "联网搜索：$msg",
                                fontSize = 12.sp,
                                color = if (isOk) iosColors.green else iosColors.red
                            )
                        }
                        visionTestResult?.let { (isOk, msg) ->
                            Text(
                                text = "图片识图：$msg",
                                fontSize = 12.sp,
                                color = if (isOk) iosColors.green else iosColors.red
                            )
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
            val host = LocalSnackbarHostState.current
            Button(onClick = {
                hapticFeedback.performHapticFeedback(HapticFeedbackType.ContextClick)
                val currentSig = StudyAiHelper.buildModelSignature(baseUrl, model)
                val isVisionStillVerified = isVisionVerified && verifiedModelSignature == currentSig
                val updated = AiConfigEntity(
                    presetName = selectedPreset,
                    baseUrl = baseUrl.trim(),
                    apiKey = apiKey.trim(),
                    model = model.trim(),
                    isWebSearchEnabled = resolvedSearchMode != AiSearchMode.OFF,
                    isVisionEnabled = if (channelMode == AiChannelMode.CLOUD) isVisionEnabled else (isVisionEnabled && isVisionStillVerified),
                    isWebSearchVerified = isWebSearchVerified || resolvedSearchMode == AiSearchMode.LOCAL_FREE,
                    isVisionVerified = isVisionStillVerified,
                    verifiedModelSignature = if (isVisionStillVerified) currentSig else "",
                    channelMode = channelMode,
                    searchMode = resolvedSearchMode,
                    cloudBaseUrl = cloudBaseUrl.trim().ifBlank { "https://api.coren.xin/studymate" }
                )
                StudyAiHelper.saveConfig(context, updated)
                onSaved(updated)
                host.displaySnackbar("已保存 AI 配置", coroutineScope)
                onDismissRequest()
            }) {
                Text("保存")
            }
        }
    )
}

@Composable
private fun CloudStatusSkeletonMetrics() {
    val iosColors = LocalIosColors.current
    val transition = rememberInfiniteTransition(label = "CloudSkeleton")
    val alpha = transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(750),
            repeatMode = RepeatMode.Reverse
        ),
        label = "CloudSkeletonAlpha"
    ).value
    val boneColor = iosColors.secondaryLabel.copy(alpha = alpha * 0.32f)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(3) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(iosColors.card)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.65f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(boneColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.55f)
                            .height(16.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(boneColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(boneColor)
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.68f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(boneColor)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.28f)
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(boneColor)
            )
        }
    }
}


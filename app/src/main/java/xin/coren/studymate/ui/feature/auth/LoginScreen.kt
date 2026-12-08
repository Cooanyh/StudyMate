package xin.coren.studymate.ui.feature.auth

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import xin.coren.studymate.R
import xin.coren.studymate.core.LocalSnackbarHostState
import xin.coren.studymate.core.displaySnackbar
import xin.coren.studymate.data.auth.StudyHttpClient
import xin.coren.studymate.data.auth.StudySessionStore
import xin.coren.studymate.ui.components.IosDivider
import xin.coren.studymate.ui.components.IosGroupedRow
import xin.coren.studymate.ui.components.IosGroupedSection
import xin.coren.studymate.ui.components.IosTextField
import xin.coren.studymate.ui.theme.LocalIosColors

@Serializable
object LoginDestination

@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = LocalSnackbarHostState.current
    val iosColors = LocalIosColors.current
    val accountStore by StudySessionStore.storeFlow.collectAsState()

    var phoneNumber by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isPasswordVisible by remember { mutableStateOf(false) }
    var isLoggingIn by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(iosColors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(20.dp))
        Image(
            painter = painterResource(R.drawable.ic_app_logo),
            contentDescription = "学伴",
            modifier = Modifier
                .size(84.dp)
                .clip(RoundedCornerShape(20.dp))
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "学伴 StudyMate",
            color = iosColors.label,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "登录学习通账号以同步课程与学习任务",
            color = iosColors.secondaryLabel,
            fontSize = 13.sp
        )
        Spacer(modifier = Modifier.height(26.dp))

        IosGroupedSection(header = "账号登录") {
            Column(modifier = Modifier.padding(16.dp)) {
                IosTextField(
                    value = phoneNumber,
                    onValueChange = { phoneNumber = it },
                    placeholder = "手机号",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone)
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IosTextField(
                        value = password,
                        onValueChange = { password = it },
                        placeholder = "密码",
                        modifier = Modifier.weight(1f),
                        visualTransformation = if (isPasswordVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        }
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                        Icon(
                            painter = painterResource(
                                if (isPasswordVisible) R.drawable.ic_eye_off else R.drawable.ic_eye
                            ),
                            contentDescription = "切换密码可见性",
                            tint = iosColors.secondaryLabel,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
                Button(
                    onClick = {
                        coroutineScope.launch {
                            isLoggingIn = true
                            runCatching {
                                StudyHttpClient.login(context, phoneNumber, password)
                            }.onSuccess {
                                onLoginSuccess()
                            }.onFailure { err ->
                                if (err is CancellationException) throw err
                                snackbarHostState.displaySnackbar(
                                    err.message ?: "登录失败",
                                    coroutineScope
                                )
                            }
                            isLoggingIn = false
                        }
                    },
                    enabled = !isLoggingIn && phoneNumber.isNotBlank() && password.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = iosColors.primary,
                        contentColor = Color.White
                    )
                ) {
                    if (isLoggingIn) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Text(
                            text = "登录",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        if (accountStore.accounts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(20.dp))
            IosGroupedSection(header = "已保存账号（点击快速切换）") {
                accountStore.accounts.forEachIndexed { index, session ->
                    if (index > 0) IosDivider()
                    IosGroupedRow(
                        title = "${session.name}（${session.phoneNumber}）",
                        subtitle = session.schoolName.ifBlank { "点击恢复会话" },
                        onClick = {
                            if (!isLoggingIn) {
                                coroutineScope.launch {
                                    isLoggingIn = true
                                    runCatching {
                                        StudyHttpClient.switchAccount(context, session)
                                    }.onSuccess {
                                        onLoginSuccess()
                                    }.onFailure { err ->
                                        if (err is CancellationException) throw err
                                        snackbarHostState.displaySnackbar(
                                            err.message ?: "切换账号失败",
                                            coroutineScope
                                        )
                                    }
                                    isLoggingIn = false
                                }
                            }
                        }
                    )
                }
            }
        }
    }
}

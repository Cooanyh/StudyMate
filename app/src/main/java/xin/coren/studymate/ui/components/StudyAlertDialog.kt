package xin.coren.studymate.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import xin.coren.studymate.ui.theme.LocalIosColors

@Composable
fun StudyAlertDialog(
    title: String,
    message: String,
    confirmText: String = "确定",
    dismissText: String? = "取消",
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit = onDismissRequest
) {
    val iosColors = LocalIosColors.current
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(16.dp),
        containerColor = iosColors.card,
        title = {
            Text(
                text = title,
                color = iosColors.label,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            Text(
                text = message,
                color = iosColors.secondaryLabel,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmText,
                    color = iosColors.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = dismissText?.let { text ->
            {
                TextButton(onClick = onDismissRequest) {
                    Text(
                        text = text,
                        color = iosColors.secondaryLabel
                    )
                }
            }
        }
    )
}

@Composable
fun StudyAlertDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable (SnackbarHostState) -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable (() -> Unit)? = null
) {
    val iosColors = LocalIosColors.current
    val dialogSnackbarHost = remember { SnackbarHostState() }
    AlertDialog(
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(16.dp),
        containerColor = iosColors.card,
        title = title,
        text = {
            Box {
                text(dialogSnackbarHost)
                SnackbarHost(
                    hostState = dialogSnackbarHost,
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            }
        },
        confirmButton = confirmButton,
        dismissButton = dismissButton
    )
}

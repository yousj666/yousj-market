package top.app.market.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import top.app.market.domain.repository.FeedbackRepository
import top.app.market.domain.repository.FeedbackSubmission
import top.app.market.domain.repository.FeedbackType
import top.app.market.platform.UiPlatform
import top.app.market.resources.Res
import top.app.market.resources.feedback_empty_content
import top.app.market.resources.feedback_failed

@Immutable
data class FeedbackUiState(
    val type: FeedbackType = FeedbackType.BUG,
    val content: String = "",
    val contact: String = "",
    val submitting: Boolean = false,
    val submitted: Boolean = false,
    val errorMessage: String = "",
    /** 提交失败时是否显示“改用邮件发送”回退。 */
    val showEmailFallback: Boolean = false,
)

class FeedbackViewModel(
    private val feedback: FeedbackRepository,
    private val uiPlatform: UiPlatform,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FeedbackUiState())
    val uiState: StateFlow<FeedbackUiState> = _uiState.asStateFlow()

    val appVersion: String = misc.VersionInfo.VERSION_NAME
    val deviceInfo: String = uiPlatform.deviceInfoSummary()

    fun setType(type: FeedbackType) = _uiState.update { it.copy(type = type) }
    fun setContent(value: String) = _uiState.update { it.copy(content = value) }
    fun setContact(value: String) = _uiState.update { it.copy(contact = value) }

    fun submit() {
        val state = _uiState.value
        if (state.submitting || state.submitted) return
        if (state.content.isBlank()) {
            viewModelScope.launch {
                _uiState.update { it.copy(errorMessage = getString(Res.string.feedback_empty_content)) }
            }
            return
        }
        _uiState.update { it.copy(submitting = true, errorMessage = "", showEmailFallback = false) }
        viewModelScope.launch {
            runCatching {
                feedback.submit(
                    FeedbackSubmission(
                        type = state.type,
                        content = state.content.trim(),
                        contact = state.contact.trim(),
                        appVersion = appVersion,
                        androidVersion = uiPlatform.androidVersion(),
                        deviceModel = uiPlatform.deviceModel(),
                    ),
                )
            }.onSuccess {
                _uiState.update { it.copy(submitting = false, submitted = true) }
            }.onFailure {
                _uiState.update {
                    it.copy(
                        submitting = false,
                        errorMessage = getString(Res.string.feedback_failed),
                        showEmailFallback = true,
                    )
                }
            }
        }
    }

    /** 提交失败时的回退：用邮件应用发到 yousj@yousj.cc，正文带反馈内容和设备信息。 */
    fun sendViaEmail() {
        val state = _uiState.value
        val typeLabel = when (state.type) {
            FeedbackType.BUG -> "问题反馈"
            FeedbackType.SUGGESTION -> "功能建议"
            FeedbackType.OTHER -> "其他"
        }
        val body = buildString {
            append("类型：").append(typeLabel).append("\n")
            append("应用版本：").append(appVersion).append("\n")
            append("设备信息：").append(deviceInfo).append("\n")
            append("联系方式：").append(state.contact.trim()).append("\n")
            append("--------------------\n")
            append(state.content.trim()).append("\n")
        }
        uiPlatform.sendEmail(
            to = FEEDBACK_EMAIL,
            subject = "Yousj Market 反馈：$typeLabel",
            body = body,
        )
    }

    fun clearError() = _uiState.update { it.copy(errorMessage = "", showEmailFallback = false) }

    private companion object {
        const val FEEDBACK_EMAIL = "yousj@yousj.cc"
    }
}

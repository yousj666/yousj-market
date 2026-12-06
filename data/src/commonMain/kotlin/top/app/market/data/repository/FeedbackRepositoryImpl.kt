package top.app.market.data.repository

import io.ktor.client.HttpClient
import io.ktor.client.request.forms.submitForm
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import top.app.market.domain.repository.FeedbackRepository
import top.app.market.domain.repository.FeedbackSubmission

/**
 * 意见反馈提交：POST 表单到 yousj.cc/market/feedback.php（直连客户端，国内可达）。
 * 响应用 org.json JSONObject 手动解析，不用 kotlinx.serialization：
 * release 包开 R8 混淆会剥掉生成序列化器（v2.5.1 的教训）。
 */
internal class FeedbackRepositoryImpl(
    private val directClient: HttpClient,
) : FeedbackRepository {
    override suspend fun submit(submission: FeedbackSubmission) = withContext(Dispatchers.IO) {
        val content = submission.content.trim()
        require(content.isNotEmpty()) { "反馈内容不能为空" }
        require(content.length <= MAX_CONTENT_LENGTH) { "反馈内容不能超过 5000 字" }
        val response = directClient.submitForm(
            url = FEEDBACK_URL,
            formParameters = parameters {
                append("type", submission.type.token)
                append("content", content)
                append("contact", submission.contact.trim())
                append("app_version", submission.appVersion)
                append("android_version", submission.androidVersion)
                append("device_model", submission.deviceModel)
            },
        )
        val body = response.bodyAsText()
        if (!response.status.isSuccess()) {
            throw IllegalStateException("反馈提交失败（HTTP ${response.status.value}）")
        }
        val root = runCatching { JSONObject(body) }.getOrNull()
            ?: throw IllegalStateException("反馈提交失败：服务器返回了无效数据")
        if (!root.optBoolean("ok", false)) {
            throw IllegalStateException(root.optString("error").ifBlank { "反馈提交失败" })
        }
    }

    private companion object {
        const val FEEDBACK_URL = "https://yousj.cc/market/feedback.php"
        const val MAX_CONTENT_LENGTH = 5000
    }
}

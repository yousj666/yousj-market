package top.app.market.domain.repository

/** 意见反馈类型，对应后端 feedback.php 的 type 字段。 */
enum class FeedbackType(val token: String) {
    BUG("bug"),
    SUGGESTION("suggestion"),
    OTHER("other"),
}

data class FeedbackSubmission(
    val type: FeedbackType,
    val content: String,
    val contact: String = "",
    val appVersion: String = "",
    val androidVersion: String = "",
    val deviceModel: String = "",
)

/** 意见反馈提交：POST 到 yousj.cc/market/feedback.php。失败时抛错，由调用方提示并提供邮件回退。 */
interface FeedbackRepository {
    suspend fun submit(submission: FeedbackSubmission)
}

package top.app.market.platform

interface UiPlatform {
    val packageInstallationSupported: Boolean
    fun showToast(message: String)
    fun openAppSettings(): Boolean
    fun openUnknownSourcesSettings(): Boolean
    fun openInOtherAppStore(packageName: String): Boolean = false
    fun requestInstalledAppsPermission(onResult: (Boolean) -> Unit): Boolean
    fun requestPostNotificationsPermission(onResult: () -> Unit): Boolean
    suspend fun saveImageToPictures(url: String, fileName: String): ImageSaveResult

    /** 分享一段文本：移动端拉起系统分享面板，桌面端复制到剪贴板。 */
    fun shareText(text: String): ShareResult = ShareResult.Unsupported

    /** 复制一段文本到剪贴板；不支持时返回 false。 */
    fun copyText(text: String): Boolean = false

    /**
     * 已装应用查到更新时发一条系统通知。调用方已按“同一版本只提醒一次”去重，
     * 文案由调用方按当前语言拼好；未授权通知或平台不支持时静默跳过，不抛错。
     */
    fun notifyUpdatesAvailable(title: String, text: String) {}

    /** 读取剪贴板文本；剪贴板自上次读取后没有变化时返回 null，避免重复读取（Android 每次读取会提示用户）。 */
    suspend fun readNewClipboardText(): String? = null

    /** 设备信息摘要（反馈自动附带），如 "Xiaomi 17 Pro · Android 14"。不支持时返回空。 */
    fun deviceInfoSummary(): String = ""

    /** Android 版本，如 "Android 14 (API 34)"；不支持时返回空。 */
    fun androidVersion(): String = ""

    /** 机型，如 "Xiaomi 17 Pro"；不支持时返回空。 */
    fun deviceModel(): String = ""

    /** 用邮件应用发邮件（ACTION_SENDTO mailto）。返回 false 表示没有可用的邮件应用。 */
    fun sendEmail(to: String, subject: String, body: String): Boolean = false
}

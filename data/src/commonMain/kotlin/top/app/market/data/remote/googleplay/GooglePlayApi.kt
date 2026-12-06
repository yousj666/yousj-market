package top.app.market.data.remote.googleplay

import io.ktor.client.HttpClient
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.app.market.data.platform.gunzip
import top.app.market.domain.exception.MarketException
import top.app.market.domain.model.download.DownloadMeta
import top.app.market.domain.model.download.DownloadPart
import top.app.market.domain.model.installed.InstalledPackage
import top.app.market.domain.model.market.AppDetail
import top.app.market.domain.model.market.AppScreenshot
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.market.ScreenshotOrientation
import top.app.market.domain.model.market.SearchPage
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.DurationUnit
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlin.time.toDuration

private const val Host = "https://android.clients.google.com/fdfe"
private const val ApiHost = "https://play.googleapis.com/fdfe"
private const val SearchPageSize = 20
private const val BulkBatchSize = 40
private const val MAX_DETAILS_FALLBACK_PER_BATCH = 8
private const val SearchCacheMaxEntries = 64
private const val DeliveryOk = 1L
private const val ImageTypeScreenshot = 1L
private const val ImageTypeIcon = 4L
private val PackagePattern = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")
private val HtmlTag = Regex("<[^>]+>")

/** 从 Play 响应里提取出的应用文档。 */
internal data class GooglePlayDoc(
    val packageName: String,
    val title: String,
    val developer: String,
    val description: String,
    val versionCode: Long,
    val versionName: String,
    val icon: String,
    val screenshots: List<String>,
    val size: Long,
    val rating: Double,
    val downloadCount: Long,
    val changeLog: String,
)

internal class GooglePlayDelivery(
    val baseUrl: String,
    val baseSize: Long,
    val sha256: String,
    val splits: List<Split>,
    val cookies: List<Pair<String, String>>,
) {
    class Split(val name: String, val url: String, val size: Long)
}

/**
 * Google Play（匿名会话）数据层：搜索、详情、批量查版本、下载地址。
 *
 * 协议字段编号按 Play 公开的 protobuf 定义编写，2026-12-05 已用真实服务
 * （play.googleapis.com/fdfe，匿名会话）核对过 details：文档在
 * ResponseWrapper.payload.detailsResponse.doc，图标/截图字段号与评分字段号
 * 与实测一致；但同一份 details 响应里 AppDetails 没有 versionCode /
 * versionName / 大小 / 更新日志字段，版本信息只能走 bulkDetails 拿。
 * search 与 bulkDetails 在该 host 上只回空壳（无文档条目），须在
 * android.clients.google.com 或真机上再核一次。
 *
 * 防 429 共五层：① fdfe 请求最小间隔节流；② 429/5xx/传输失败指数退避重试，
 * 遵守 Retry-After；③ 429 必换会话（强制刷新，不只 401 才刷），同一会话连
 * 续失败满阈值后自动换发放器账号；④ 搜索结果短时缓存；⑤ checkUpdates 逐批
 * 串行，绝不并行爆冲。
 */
internal class GooglePlayApi(
    private val client: HttpClient,
    private val sessions: GooglePlaySessionProvider,
    private val config: GooglePlayConfig,
) {
    private val throttleMutex = Mutex()
    private var lastRequestMark: TimeMark? = null

    private val searchCache = LinkedHashMap<String, CachedSearch>()
    private val searchCacheMutex = Mutex()

    private class CachedSearch(val page: SearchPage, val at: TimeMark)

    suspend fun search(keyword: String, page: Int): SearchPage {
        val query = keyword.trim()
        if (query.isEmpty()) return SearchPage(emptyList(), hasMore = false)
        val cacheKey = "${query.lowercase()}|$page"
        val cached = searchCacheMutex.withLock {
            val hit = searchCache[cacheKey]
            if (hit != null && hit.at.elapsedNow() < config.searchCacheTtl) hit.page else null
        }
        if (cached != null) return cached

        val root = fdfe("$Host/search") {
            parameter("c", 3)
            parameter("q", query)
            parameter("n", SearchPageSize)
            parameter("o", page * SearchPageSize)
        }
        val docs = LinkedHashMap<String, GooglePlayDoc>()
        collectDocs(root, docs)
        val result = if (docs.isEmpty()) {
            SearchPage(emptyList(), hasMore = false)
        } else {
            // 搜索结果里的图标常缺失，用批量详情补全
            val detailed = runCatching { bulkDetails(docs.keys.toList()) }.getOrDefault(emptyList())
                .associateBy { it.packageName }
            val items = docs.values.map { (detailed[it.packageName] ?: it).toAppInfo() }
            SearchPage(items = items, hasMore = docs.size >= SearchPageSize)
        }
        searchCacheMutex.withLock {
            if (searchCache.size >= SearchCacheMaxEntries) {
                searchCache.keys.firstOrNull()?.let { searchCache.remove(it) }
            }
            searchCache[cacheKey] = CachedSearch(result, TimeSource.Monotonic.markNow())
        }
        return result
    }

    suspend fun appDetail(packageName: String): AppDetail {
        val pkg = packageName.trim()
        val doc = detailsDoc(pkg)
            ?: throw MarketException("Google Play 未找到该应用：$pkg")
        val description = cleanHtml(doc.description)
        return AppDetail(
            app = doc.toAppInfo(),
            brief = description.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
            introduction = description,
            changeLog = doc.changeLog,
            category = "",
            ageClassification = "",
            downloadCount = doc.downloadCount,
            registrationNum = "",
            privacyUrl = "",
            screenshots = doc.screenshots.map { AppScreenshot(url = it, orientation = ScreenshotOrientation.PORTRAIT) },
            comments = emptyList(),
            sameDeveloperApps = emptyList(),
        )
    }

    suspend fun downloadMeta(app: MarketAppInfo): DownloadMeta {
        val versionCode = app.versionCode.takeIf { it > 0 }
            ?: bulkDetails(listOf(app.packageName)).firstOrNull()?.versionCode
            ?: throw MarketException("Google Play 未找到该应用：${app.packageName}")
        val delivery = delivery(app.packageName, versionCode)

        val headers = delivery.cookies.takeIf { it.isNotEmpty() }
            ?.let { mapOf(HttpHeaders.Cookie to it.joinToString("; ") { (name, value) -> "$name=$value" }) }
            .orEmpty()
        val parts = buildList {
            add(DownloadPart("base", "base", delivery.baseUrl, delivery.baseSize, delivery.sha256))
            delivery.splits.forEach { add(DownloadPart(it.name, "split", it.url, it.size)) }
        }
        return DownloadMeta(
            appId = app.appId,
            packageName = app.packageName,
            displayName = app.displayName,
            versionName = app.versionName,
            versionCode = versionCode,
            url = delivery.baseUrl,
            size = parts.sumOf(DownloadPart::size),
            parts = parts,
            icon = app.icon,
            changeLog = app.changeLog,
            requestHeaders = headers,
            source = AppSource.GOOGLE_PLAY,
        )
    }

    /** 已装应用里 Play 上版本号更高的，逐批串行查询（节流保证最小间隔）。 */
    suspend fun checkUpdates(installed: List<InstalledPackage>): List<MarketAppInfo> {
        if (installed.isEmpty()) return emptyList()
        val localByPackage = installed.associateBy(InstalledPackage::packageName)
        val remote = buildList {
            for (batch in localByPackage.keys.chunked(BulkBatchSize)) {
                // 批量查：429 耗尽内部重试后仍失败时，再退避重试一次，
                // 还不行就逐个 details() 补查，绝不让整批直接丢掉。
                val docs = bulkDetailsWithRetry(batch)
                addAll(docs)
                val returned = docs.map { it.packageName }.toSet()
                // bulkDetails 没回的包名，用 details() 逐个补查
                // （实测：bulkDetails 只回 com.tencent.mm、漏了 com.facebook.aura，
                // 而 details() 能正常查到 Muse）。每批最多补 8 个，避免整批失败时
                // 逐个补查拖垮整轮检查，剩下的下次检查再补。
                val missing = batch.filter { it !in returned }.take(MAX_DETAILS_FALLBACK_PER_BATCH)
                for (pkg in missing) {
                    val doc = runCatching { detailsDoc(pkg) }.getOrNull() ?: continue
                    if (doc.versionCode > 0L) {
                        add(doc)
                    } else {
                        // details() 有时不带 versionCode，再用单包 bulkDetails 补一次。
                        runCatching { bulkDetails(listOf(pkg)).firstOrNull() }
                            .getOrNull()?.takeIf { it.versionCode > 0L }?.let { add(it) }
                    }
                }
            }
        }
        return remote.mapNotNull { doc ->
            val local = localByPackage[doc.packageName] ?: return@mapNotNull null
            if (doc.versionCode <= local.versionCode) return@mapNotNull null
            doc.toAppInfo()
        }
    }

    /**
     * 批量查带一次外层重试：fdfe() 内部已做 429 退避重试 + 换会话，
     * 耗尽后仍失败时这里再退避重试一次，仍失败才返回空（由调用方逐个补查）。
     */
    private suspend fun bulkDetailsWithRetry(packages: List<String>): List<GooglePlayDoc> {
        var attempt = 0
        while (true) {
            val result = runCatching { bulkDetails(packages) }
            if (result.isSuccess) return result.getOrDefault(emptyList())
            if (attempt >= 1) return emptyList()
            attempt++
            delay(config.baseBackoffMs)
        }
    }

    /**
     * 单包详情：details() 在 play.googleapis.com 上实测能查到 bulkDetails
     * 漏掉的包（如 Muse com.facebook.aura）。先走 appDetail 同款 Host，
     * 失败时换 ApiHost 再试一次。
     */
    private suspend fun detailsDoc(packageName: String): GooglePlayDoc? {
        val pkg = packageName.trim()
        val root = try {
            fdfe("$Host/details") { parameter("doc", pkg) }
        } catch (_: Throwable) {
            fdfe("$ApiHost/details") { parameter("doc", pkg) }
        }
        // 实测：文档在 payload.detailsResponse.doc；保留旧路径作回退
        return (root.msg(1)?.msg(2)?.msg(4) ?: root.msg(2)?.msg(4))?.let(::toDoc)
    }

    private suspend fun bulkDetails(packages: List<String>): List<GooglePlayDoc> {
        if (packages.isEmpty()) return emptyList()
        val body = PbWriter().apply {
            packages.forEach { string(1, it) }
            bool(3, true)
        }.toByteArray()
        val root = fdfe("$ApiHost/bulkDetails", body)
        val response = root.msg(1)?.msg(19) ?: return emptyList()
        return response.msgs(1).mapNotNull { entry -> entry.msg(1)?.let(::toDoc) }
    }

    private suspend fun delivery(packageName: String, versionCode: Long): GooglePlayDelivery {
        val root = fdfe("$ApiHost/delivery") {
            parameter("doc", packageName)
            parameter("vc", versionCode)
            parameter("ot", 1)
        }
        val response = root.msg(1)?.msg(21) ?: throw MarketException("Google Play 未返回下载信息")
        val status = response.long(1)
        // 实测：未 acquire 的有效 vc 也回 status=2；acquire 请求格式尚未验证，
        // 见 downloadMeta 注释——先按原语义抛错，不把半截下载交给安装管线。
        if (status != DeliveryOk) throw MarketException("Google Play 未提供下载（status=$status）")
        val data = response.msg(2) ?: throw MarketException("Google Play 未返回下载信息")
        val baseUrl = data.str(3).ifBlank { throw MarketException("Google Play 未返回下载地址") }
        if (!baseUrl.startsWith("https://", ignoreCase = true)) {
            throw MarketException("Google Play 返回了不安全的下载地址")
        }
        return GooglePlayDelivery(
            baseUrl = baseUrl,
            baseSize = data.long(1),
            sha256 = toHex(data.str(19)),
            splits = data.msgs(15).mapNotNull { split ->
                val url = split.str(4).ifBlank { split.str(5) }
                if (url.isBlank() || !url.startsWith("https://", ignoreCase = true)) {
                    null
                } else {
                    GooglePlayDelivery.Split(split.str(1), url, split.long(2))
                }
            },
            cookies = data.msgs(5).map { it.str(1) to it.str(2) }.filter { it.first.isNotBlank() },
        )
    }

    /**
     * 请求 fdfe 接口并解出 ResponseWrapper。
     * 429：遵守 Retry-After 指数退避重试，且每次重试前强制换会话（共享账号已被限流，
     * 沿用旧会话只会继续吃 429）；401：刷新会话重试一次；5xx 与传输层失败同样退避重试。
     */
    private suspend fun fdfe(
        url: String,
        body: ByteArray? = null,
        configure: HttpRequestBuilder.() -> Unit = {},
    ): PbMessage {
        var forceSessionRefresh = false
        var refreshedForAuth = false
        var attempt = 0
        while (true) {
            throttle()
            val session = sessions.get(forceRefresh = forceSessionRefresh)
            forceSessionRefresh = false
            val response = try {
                send(url, body, session, configure)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                sessions.noteFailure()
                if (attempt >= config.maxAttempts - 1) {
                    throw MarketException("Google Play 请求失败（${error.message ?: "网络错误"}）")
                }
                delay(retryDelayMillis(null, attempt, config.baseBackoffMs, config.maxBackoffMs))
                attempt++
                continue
            }
            when (response.status) {
                HttpStatusCode.Unauthorized -> {
                    sessions.noteFailure()
                    drain(response)
                    if (refreshedForAuth) throw MarketException("Google Play 会话已失效，请稍后再试")
                    refreshedForAuth = true
                    forceSessionRefresh = true
                }
                HttpStatusCode.TooManyRequests -> {
                    sessions.noteFailure()
                    val retryAfter = response.headers[HttpHeaders.RetryAfter]
                    drain(response)
                    if (attempt >= config.maxAttempts - 1) {
                        throw MarketException("Google Play 请求过于频繁（429），请稍后再试")
                    }
                    delay(retryDelayMillis(retryAfter, attempt, config.baseBackoffMs, config.maxBackoffMs))
                    forceSessionRefresh = true
                    attempt++
                }
                else -> {
                    if (!response.status.isSuccess()) {
                        val status = response.status
                        drain(response)
                        if (status.value in 500..599 && attempt < config.maxAttempts - 1) {
                            delay(retryDelayMillis(null, attempt, config.baseBackoffMs, config.maxBackoffMs))
                            attempt++
                            continue
                        }
                        throw MarketException("Google Play 请求失败（HTTP ${status.value}）")
                    }
                    sessions.noteSuccess()
                    var bytes = response.readRawBytes()
                    if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) bytes = gunzip(bytes)
                    val root = PbMessage.tryParse(bytes) ?: throw MarketException("Google Play 返回了无法解析的响应")
                    if (root.msg(1) == null) {
                        val message = root.msg(2)?.str(2).orEmpty()
                        throw MarketException(message.ifBlank { "Google Play 返回了空响应" })
                    }
                    return root
                }
            }
        }
    }

    /** 读掉错误响应体，释放连接；失败时忽略。 */
    private suspend fun drain(response: HttpResponse) {
        runCatching { response.readRawBytes() }
    }

    /**
     * Play 请求节流：任意两次 fdfe 调用之间至少间隔 [GooglePlayConfig.minRequestIntervalMs]。
     * 下一次可发时刻按“上次计划发出时刻 + 间隔”算，突发排队不会把间隔压塌。
     */
    private suspend fun throttle() {
        val waitMs = throttleMutex.withLock {
            val now = TimeSource.Monotonic.markNow()
            val last = lastRequestMark
            val wait = if (last == null) {
                0L
            } else {
                (config.minRequestIntervalMs - last.elapsedNow().inWholeMilliseconds).coerceAtLeast(0L)
            }
            lastRequestMark = now + wait.toDuration(DurationUnit.MILLISECONDS)
            wait
        }
        if (waitMs > 0) delay(waitMs)
    }

    private suspend fun send(
        url: String,
        body: ByteArray?,
        session: GooglePlaySession,
        configure: HttpRequestBuilder.() -> Unit,
    ): HttpResponse {
        val build: HttpRequestBuilder.() -> Unit = {
            header(HttpHeaders.Authorization, "Bearer ${session.authToken}")
            header(HttpHeaders.UserAgent, userAgent())
            header(HttpHeaders.AcceptLanguage, config.language)
            header("X-DFE-Device-Id", session.gsfId)
            header("X-DFE-Client-Id", "am-android-google")
            header("X-DFE-Network-Type", "4")
            header("X-DFE-Request-Params", "timeoutMs=4000")
            header("X-DFE-MCCMNC", GooglePlayDevice.Mccmnc)
            header("X-DFE-UserLanguages", config.language.replace('-', '_'))
            if (session.dfeCookie.isNotBlank()) header("X-DFE-Cookie", session.dfeCookie)
            if (session.deviceConfigToken.isNotBlank()) header("X-DFE-Device-Config-Token", session.deviceConfigToken)
            if (session.checkInConsistencyToken.isNotBlank()) {
                header("X-DFE-Device-Checkin-Consistency-Token", session.checkInConsistencyToken)
            }
            configure()
        }
        return if (body == null) {
            client.get(url, build)
        } else {
            client.post(url) {
                build()
                header(HttpHeaders.ContentType, "application/x-protobuf")
                setBody(body)
            }
        }
    }

    private fun userAgent(): String =
        "Android-Finsky/${GooglePlayDevice.VendingVersionString} " +
            "(api=3,versionCode=${GooglePlayDevice.VendingVersionCode},sdk=${GooglePlayDevice.Sdk}," +
            "isWideScreen=0,supportedAbis=${GooglePlayDevice.Abi})"

    /** 递归遍历结构未知的响应，收集所有应用文档（按包名去重，保持出现顺序）。 */
    private fun collectDocs(node: PbMessage, out: MutableMap<String, GooglePlayDoc>) {
        for (child in node.children()) {
            val doc = if (isAppDoc(child)) toDoc(child) else null
            if (doc != null) {
                out.putIfAbsent(doc.packageName, doc)
            } else {
                collectDocs(child, out)
            }
        }
    }

    private fun isAppDoc(message: PbMessage): Boolean =
        PackagePattern.matches(message.str(1)) && message.str(5).isNotBlank() && message.msg(13)?.msg(1) != null

    private fun toDoc(doc: PbMessage): GooglePlayDoc? {
        val app = doc.msg(13)?.msg(1)
        val packageName = doc.str(1).ifBlank { app?.str(14).orEmpty() }
        if (packageName.isBlank()) return null
        val images = doc.msgs(10)
        // 实测：评分既有 fixed32 字段 2（约 3.83），也有字符串字段 17（"3.8"），以后者兜底
        val ratingMessage = doc.msg(14)
        val rating = ratingMessage?.float(2)?.toDouble()?.takeIf { it > 0.0 }
            ?: ratingMessage?.str(17)?.toDoubleOrNull()
            ?: 0.0
        // 实测：下载量字符串是中文 "超过1,000,000,000次下载"，数字过滤后可用；字段 53 是原始数量兜底
        val downloadCount = app?.str(13)?.filter(Char::isDigit)?.toLongOrNull()
            ?: app?.long(53)?.takeIf { it > 0L }
            ?: 0L
        return GooglePlayDoc(
            packageName = packageName,
            title = doc.str(5),
            developer = doc.str(6).ifBlank { app?.str(1).orEmpty() },
            description = doc.str(7),
            // 注意：2026-12-05 实测 details 响应里 AppDetails 没有 versionCode(3) /
            // versionName(4) / 大小(17) / 更新日志(15) 字段，这些值只能走 bulkDetails；
            // 字段号先保留，待 android.clients.google.com 一侧核对后再定。
            versionCode = app?.long(3) ?: 0L,
            versionName = app?.str(4).orEmpty(),
            icon = images.firstOrNull { it.long(1) == ImageTypeIcon }?.str(5).orEmpty(),
            screenshots = images.filter { it.long(1) == ImageTypeScreenshot }.map { it.str(5) }.filter(String::isNotBlank),
            size = app?.msgs(17)?.firstOrNull()?.long(3) ?: 0L,
            rating = rating,
            downloadCount = downloadCount,
            changeLog = cleanHtml(app?.str(15).orEmpty()),
        )
    }

    private fun GooglePlayDoc.toAppInfo() = MarketAppInfo(
        appId = packageName.hashCode().toLong(),
        packageName = packageName,
        displayName = title.ifBlank { packageName },
        publisherName = developer,
        versionName = versionName,
        versionCode = versionCode,
        icon = icon,
        apkSize = size,
        ratingScore = rating.coerceIn(0.0, 5.0),
        changeLog = changeLog,
        openLink = "https://play.google.com/store/apps/details?id=$packageName",
        source = AppSource.GOOGLE_PLAY,
        downloadCount = downloadCount,
    )

    private fun cleanHtml(raw: String): String =
        raw.replace("<br>", "\n").replace("<br/>", "\n").replace("</li>", "\n").replace("<li>", "• ")
            .let { HtmlTag.replace(it, "") }
            .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&#39;", "'")
            .trim()

    /** Play 的校验值是 base64 编码；下载器按十六进制长度识别算法，所以统一转成十六进制。 */
    @OptIn(ExperimentalEncodingApi::class)
    private fun toHex(value: String): String {
        if (value.isBlank()) return ""
        val trimmed = value.trim()
        if (trimmed.length == 64 && trimmed.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }) {
            return trimmed.lowercase()
        }
        val bytes = runCatching {
            Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)
                .decode(trimmed.replace('+', '-').replace('/', '_'))
        }.getOrNull() ?: return ""
        if (bytes.size != 32) return ""
        return bytes.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }
}

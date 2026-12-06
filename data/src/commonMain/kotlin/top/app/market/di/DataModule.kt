package top.app.market.di

import top.app.market.data.beta.BetaUpdateCheckerImpl
import top.app.market.data.download.RecordingDownloadRepositoryImpl
import top.app.market.data.store.UserAccountRepositoryImpl
import top.app.market.data.store.WishlistRepositoryImpl
import top.app.market.domain.repository.BetaUpdateChecker
import top.app.market.domain.repository.UserAccountRepository
import top.app.market.domain.repository.WishlistRepository
import top.app.market.data.platform.debugLog
import top.app.market.data.remote.honor.HonorApi
import top.app.market.data.remote.honor.HonorProtocol
import top.app.market.data.remote.huawei.HuaweiApi
import top.app.market.data.remote.huawei.HuaweiProtocol
import top.app.market.data.remote.oppo.OppoApi
import top.app.market.data.remote.samsung.SamsungApi
import top.app.market.data.remote.taptap.TapTapApi
import top.app.market.data.remote.taptap.TapTapApiConfig
import top.app.market.data.remote.vivo.VivoApi
import top.app.market.data.remote.vivo.VivoAuroraApi
import top.app.market.data.remote.vivo.VivoUpdateApi
import top.app.market.data.remote.wandoujia.WandoujiaApi
import top.app.market.data.remote.wandoujia.WandoujiaApiConfig
import top.app.market.data.remote.xiaomi.UpdateInfoCache
import top.app.market.data.remote.xiaomi.XiaomiApi
import top.app.market.data.remote.xiaomi.XiaomiClient
import top.app.market.data.remote.xiaomi.XiaomiHttpClient
import top.app.market.data.remote.box7723.Box7723Api
import top.app.market.data.remote.box7723.Box7723ApiConfig
import top.app.market.data.remote.fdroid.FDroidApi
import top.app.market.data.repository.AnonymousAccountRepositoryImpl
import top.app.market.data.repository.AppUpdateRepositoryImpl
import top.app.market.domain.repository.AppUpdateRepository
import top.app.market.data.repository.Box7723RepositoryImpl
import top.app.market.data.remote.tencent.TencentApi
import top.app.market.data.repository.TencentRepositoryImpl
import top.app.market.domain.repository.TencentRepository
import top.app.market.data.remote.coolapk.CoolapkApi
import top.app.market.data.repository.CoolapkRepositoryImpl
import top.app.market.domain.repository.CoolapkRepository
import top.app.market.data.remote.apkpure.ApkpureApi
import top.app.market.data.repository.ApkpureRepositoryImpl
import top.app.market.domain.repository.ApkpureRepository
import top.app.market.data.remote.googleplay.GooglePlayApi
import top.app.market.data.remote.googleplay.GooglePlayConfig
import top.app.market.data.remote.googleplay.GooglePlaySessionProvider
import top.app.market.data.repository.FDroidRepositoryImpl
import top.app.market.data.repository.GooglePlayRepositoryImpl
import top.app.market.data.repository.HonorRepositoryImpl
import top.app.market.data.repository.HuaweiRepositoryImpl
import top.app.market.data.repository.MarketLinkResolverImpl
import top.app.market.data.repository.MarketRepositoryImpl
import top.app.market.data.repository.MarketSourceRepositoryImpl
import top.app.market.data.repository.OppoRepositoryImpl
import top.app.market.data.repository.ProfileRepositoryImpl
import top.app.market.data.repository.SamsungRepositoryImpl
import top.app.market.data.repository.TapTapRepositoryImpl
import top.app.market.data.repository.TodayRepositoryImpl
import top.app.market.data.repository.VivoRepositoryImpl
import top.app.market.data.repository.WandoujiaRepositoryImpl
import top.app.market.data.store.SearchHistoryRepositoryImpl
import top.app.market.data.store.ThemePreferencesRepositoryImpl
import top.app.market.data.store.UpdateHistoryRepositoryImpl
import top.app.market.data.store.UpdatePreferencesRepositoryImpl
import top.app.market.domain.repository.AccountRepository
import top.app.market.domain.repository.Box7723Repository
import top.app.market.domain.repository.DownloadRepository
import top.app.market.domain.repository.FDroidRepository
import top.app.market.domain.repository.GooglePlayRepository
import top.app.market.domain.repository.HonorRepository
import top.app.market.domain.repository.HuaweiRepository
import top.app.market.domain.repository.MarketLinkResolver
import top.app.market.domain.repository.MarketRepository
import top.app.market.domain.repository.MarketSourceRepository
import top.app.market.domain.repository.OppoRepository
import top.app.market.domain.repository.ProfileRepository
import top.app.market.domain.repository.SamsungRepository
import top.app.market.domain.repository.TapTapRepository
import top.app.market.domain.repository.SearchHistoryRepository
import top.app.market.domain.repository.ThemePreferencesRepository
import top.app.market.domain.repository.TodayRepository
import top.app.market.domain.repository.UpdateHistoryRepository
import top.app.market.domain.repository.UpdatePreferencesRepository
import top.app.market.domain.repository.VivoRepository
import top.app.market.domain.repository.WandoujiaRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import org.koin.core.module.Module
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.singleOf
import org.koin.core.qualifier.named
import org.koin.dsl.module

private val commonDataModule = module {
    single<CoroutineScope> {
        // 数据层后台协程的最后防线：存储/IO 异常记录日志而不是崩溃整个进程
        val handler = CoroutineExceptionHandler { _, error ->
            debugLog("DataScope") { "Uncaught exception in data scope: ${error.stackTraceToString()}" }
        }
        CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
    }
    single { Json { ignoreUnknownKeys = true; isLenient = true } }

    singleOf(::UpdatePreferencesRepositoryImpl) { bind<UpdatePreferencesRepository>() }
    singleOf(::ThemePreferencesRepositoryImpl) { bind<ThemePreferencesRepository>() }
    singleOf(::WishlistRepositoryImpl) { bind<WishlistRepository>() }
    singleOf(::UserAccountRepositoryImpl) { bind<UserAccountRepository>() }
    singleOf(::BetaUpdateCheckerImpl) { bind<BetaUpdateChecker>() }
    singleOf(::SearchHistoryRepositoryImpl) { bind<SearchHistoryRepository>() }
    singleOf(::UpdateHistoryRepositoryImpl) { bind<UpdateHistoryRepository>() }

    singleOf(::AnonymousAccountRepositoryImpl) { bind<AccountRepository>() }
    singleOf(::UpdateInfoCache)
    singleOf(::XiaomiClient)
    singleOf(::XiaomiHttpClient)
    singleOf(::XiaomiApi)
    singleOf(::ProfileRepositoryImpl) { bind<ProfileRepository>() }
    singleOf(::MarketRepositoryImpl) { bind<MarketRepository>() }
    singleOf(::TodayRepositoryImpl) { bind<TodayRepository>() }
    singleOf(::VivoApi)
    singleOf(::VivoUpdateApi)
    singleOf(::VivoAuroraApi)
    singleOf(::VivoRepositoryImpl) { bind<VivoRepository>() }
    single { WandoujiaApiConfig() }
    singleOf(::WandoujiaApi)
    singleOf(::WandoujiaRepositoryImpl) { bind<WandoujiaRepository>() }
    singleOf(::OppoApi)
    singleOf(::OppoRepositoryImpl) { bind<OppoRepository>() }
    singleOf(::SamsungApi)
    singleOf(::SamsungRepositoryImpl) { bind<SamsungRepository>() }
    singleOf(::HonorProtocol)
    singleOf(::HonorApi)
    singleOf(::HonorRepositoryImpl) { bind<HonorRepository>() }
    singleOf(::HuaweiProtocol)
    singleOf(::HuaweiApi)
    singleOf(::HuaweiRepositoryImpl) { bind<HuaweiRepository>() }
    singleOf(::MarketLinkResolverImpl) { bind<MarketLinkResolver>() }
    single { TapTapApiConfig() }
    singleOf(::TapTapApi)
    singleOf(::TapTapRepositoryImpl) { bind<TapTapRepository>() }
    single { Box7723ApiConfig() }
    singleOf(::Box7723Api)
    singleOf(::Box7723RepositoryImpl) { bind<Box7723Repository>() }
    singleOf(::FDroidApi)
    singleOf(::FDroidRepositoryImpl) { bind<FDroidRepository>() }
    singleOf(::TencentApi)
    singleOf(::TencentRepositoryImpl) { bind<TencentRepository>() }
    single { GooglePlayConfig() }
    // 国外源走系统代理：Play 会话与接口、APKPure 都用 named("proxy") 客户端；
    // 其余国内源用默认直连客户端。
    single { GooglePlaySessionProvider(get(named("proxy")), get()) }
    single { GooglePlayApi(get(named("proxy")), get(), get()) }
    singleOf(::GooglePlayRepositoryImpl) { bind<GooglePlayRepository>() }
    singleOf(::CoolapkApi)
    singleOf(::CoolapkRepositoryImpl) { bind<CoolapkRepository>() }
    single { ApkpureApi(get(named("proxy"))) }
    singleOf(::ApkpureRepositoryImpl) { bind<ApkpureRepository>() }
    singleOf(::MarketSourceRepositoryImpl) { bind<MarketSourceRepository>() }
    // 检查更新：yousj.cc（直连）主源 + GitHub API（代理）回退，两个客户端都要。
    single<AppUpdateRepository> { AppUpdateRepositoryImpl(get(), get(named("proxy"))) }
    // 意见反馈：yousj.cc 直连，国内可达。
    single<top.app.market.domain.repository.FeedbackRepository> {
        top.app.market.data.repository.FeedbackRepositoryImpl(get())
    }

    singleOf(::RecordingDownloadRepositoryImpl) { bind<DownloadRepository>() }
}

internal expect val platformDataModule: Module

/** Complete data graph loaded by an application composition root. */
val dataModules: List<Module>
    get() = listOf(commonDataModule, platformDataModule)

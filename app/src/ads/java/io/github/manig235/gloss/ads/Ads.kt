package io.github.manig235.gloss.ads

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import io.github.manig235.gloss.BuildConfig
import io.github.manig235.gloss.home.NavRow
import io.github.manig235.gloss.settings.Licenses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 광고를 켠 빌드(gloss.ads=true). Google AdMob 배너 + UMP 동의 창.
 * 순서: 동의 정보 갱신 → (필요한 지역이면) 동의 창 → 광고를 요청해도 되면 SDK 초기화 → 배너가 그때부터 광고를 받는다.
 * 개발용(debug) 빌드는 Google 테스트 광고 단위만 쓴다(build.gradle.kts).
 */
object Ads {
    const val ENABLED = true
    private const val TAG = "GlossAds"

    internal val notices: List<Licenses.Notice> = listOf(
        Licenses.Notice("Google Mobile Ads SDK · User Messaging Platform", "Google", "Google APIs 서비스 약관"),
    )

    private val started = AtomicBoolean(false)

    /** 동의 확인과 SDK 초기화가 끝나 배너가 광고를 요청해도 된다. */
    internal val ready = MutableStateFlow(false)

    /** 설정에 "광고 개인정보 설정"을 보여야 하는지(유럽 등 동의가 필요한 지역). */
    internal val privacyRequired = MutableStateFlow(false)

    fun start(activity: Activity) {
        val info = UserMessagingPlatform.getConsentInformation(activity)
        info.requestConsentInfoUpdate(
            activity,
            ConsentRequestParameters.Builder().build(),
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { error ->
                    if (error != null) Log.w(TAG, "동의 창: ${error.message}")
                    afterConsent(activity, info)
                }
            },
            { error ->
                Log.w(TAG, "동의 정보: ${error.message}")
                afterConsent(activity, info)
            },
        )
        // 지난 실행에서 받은 동의로 이미 광고를 요청할 수 있으면 갱신을 기다리지 않는다.
        afterConsent(activity, info)
    }

    private fun afterConsent(activity: Activity, info: ConsentInformation) {
        privacyRequired.value =
            info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
        if (!info.canRequestAds() || !started.compareAndSet(false, true)) return
        val app = activity.applicationContext
        // Google 권장: 초기화는 메인 스레드 밖에서.
        CoroutineScope(Dispatchers.IO).launch {
            MobileAds.initialize(app) { ready.value = true }
        }
    }

    internal fun showPrivacyOptions(activity: Activity) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { error ->
            if (error != null) Log.w(TAG, "개인정보 설정 창: ${error.message}")
        }
    }
}

/**
 * 화면 아래 고정 배너(홈·단어장). 읽기·복습 화면에는 두지 않는다.
 * 광고를 받기 전이나 못 받으면(채울 광고 없음·오프라인) 빈 띠를 남기지 않게 높이 0으로 둔다.
 */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {
    val ready by Ads.ready.collectAsState()
    if (!ready) return
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    var loaded by remember { mutableStateOf(false) }
    val adView = remember(widthDp) {
        AdView(context).apply {
            adUnitId = BuildConfig.ADMOB_BANNER_ID
            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
            adListener = object : AdListener() {
                override fun onAdLoaded() { loaded = true }
                override fun onAdFailedToLoad(error: LoadAdError) {
                    loaded = false
                    Log.i("GlossAds", "배너 없음: ${error.code} ${error.message}")
                }
            }
            loadAd(AdRequest.Builder().build())
        }
    }
    DisposableEffect(adView) { onDispose { adView.destroy() } }
    LifecycleResumeEffect(adView) {
        adView.resume()
        onPauseOrDispose { adView.pause() }
    }
    Box(
        modifier.fillMaxWidth().then(if (loaded) Modifier.navigationBarsPadding() else Modifier.height(0.dp)),
        contentAlignment = Alignment.Center,
    ) {
        key(adView) { AndroidView(factory = { adView }) }
    }
}

/** 설정 "앱 정보"의 "광고 개인정보 설정" 줄. 동의가 필요한 지역에서만 보인다(UMP 요구 사항). */
@Composable
fun AdPrivacyRow(divider: @Composable () -> Unit) {
    val required by Ads.privacyRequired.collectAsState()
    if (!required) return
    val activity = LocalContext.current.findActivity() ?: return
    divider()
    NavRow("광고 개인정보 설정") { Ads.showPrivacyOptions(activity) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

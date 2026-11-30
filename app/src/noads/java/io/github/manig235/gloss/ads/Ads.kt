package io.github.manig235.gloss.ads

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.manig235.gloss.settings.Licenses

/**
 * 광고 없는 빌드(기본, gloss.ads=false). 광고 SDK가 APK에 들어 있지 않고 아무것도 그리지 않는다.
 * 광고를 켠 빌드는 src/ads의 같은 이름 파일이 대신 들어간다 — 두 파일의 공개 모양을 똑같이 유지한다. 켜는 법: docs/ads.md
 */
object Ads {
    const val ENABLED = false
    internal val notices: List<Licenses.Notice> = emptyList()

    /** MainActivity.onCreate에서 부른다(광고 빌드: 동의 확인 → SDK 초기화). */
    fun start(activity: Activity) {}
}

/** 화면 아래 배너 자리(홈·단어장). 광고 없는 빌드는 자리도 차지하지 않는다. */
@Composable
fun AdBanner(modifier: Modifier = Modifier) {}

/** 설정 "앱 정보"의 "광고 개인정보 설정" 줄(동의가 필요한 지역에서만). [divider]는 줄 위에 그릴 구분선. */
@Composable
fun AdPrivacyRow(divider: @Composable () -> Unit) {}

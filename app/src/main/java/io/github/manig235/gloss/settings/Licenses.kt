package io.github.manig235.gloss.settings

/** 앱 정보 화면의 라이선스·제3자 고지 문구. 전체 고지는 저장소 docs/THIRD_PARTY.md. */
internal object Licenses {
    const val APP_LICENSE = "Apache-2.0"
    const val REPO_URL = "https://github.com/manig235/gloss"

    const val APP_LICENSE_TEXT =
        "Gloss는 Apache License 2.0으로 공개된 오픈소스 앱이에요.\n\n" +
            "누구나 소스 코드를 보고, 고치고, 다시 배포할 수 있어요. 다시 배포할 때는 라이선스 사본과 저작권 표시를 함께 넣어 주세요. " +
            "앱은 \"있는 그대로\" 제공되며 어떤 보증도 하지 않아요.\n\n" +
            "전문: https://www.apache.org/licenses/LICENSE-2.0"

    data class Notice(val name: String, val owner: String, val license: String)

    val thirdParty = listOf(
        Notice("Montage (Wanted Design System)", "Wanted Lab", "MIT"),
        Notice("Codex CLI", "OpenAI", "Apache-2.0"),
        Notice("영한사전: 위키낱말사전(Wiktionary) — kaikki.org 추출", "Wiktionary 기여자", "CC BY-SA 4.0"),
        Notice("Mozilla Readability.js", "Arc90 Inc · Mozilla", "Apache-2.0"),
        Notice("흔한 영어 단어 목록 (wikipedia-word-frequency)", "Ilya Semenov", "MIT"),
        Notice("Jetpack Compose · AndroidX", "The Android Open Source Project", "Apache-2.0"),
        Notice("Material Components", "Google", "Apache-2.0"),
        Notice("Kotlin · kotlinx.coroutines", "JetBrains", "Apache-2.0"),
        Notice("CA 인증서 묶음 (cacert.pem)", "Mozilla", "MPL-2.0"),
    )
}

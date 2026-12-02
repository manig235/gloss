import org.gradle.api.artifacts.component.ModuleComponentIdentifier

plugins {
    kotlin("jvm") version "2.3.20"
    application
}

group = "io.github.manig235.gloss"
// UI(desktop/ui/package.json)와 같은 버전. 배포 태그는 windows-v{버전}/mac-v{버전}.
version = "0.1.2"

// 안드로이드 앱(../app)의 플랫폼 독립 코드를 그대로 컴파일한다. 여기 넣은 파일에 android.* 의존이 생기면 PC 빌드가 깨지니
// 안드로이드 쪽을 따로 떼어 낸다(예: GraphAndroid.kt, CodexAndroid.kt, DictionaryAndroid.kt, AndroidPrefs.kt).
val shared = mapOf(
    "" to listOf("Graph"),
    "ai" to listOf("Analyzer", "AnalysisProtocol", "AnalysisQueue", "CodexAnalyzer", "FakeAnalyzer", "JsonRepair", "SentenceSplitter", "WordFrequency"),
    "codex" to listOf("AppServerClient", "ChatGptAuthManager", "ChatGptCredentials", "ChatGptOAuth", "CodexConfig", "CodexHost", "CodexLog", "CodexRuntime", "LogRedact", "ModelCatalog"),
    "data" to listOf("AnalysisStore", "ArticleStore", "DocKey", "GlossSchema", "Models", "SqlDb", "VocabStore"),
    "dict" to listOf("Dictionary", "OfflineWord", "Stopwords"),
    "reader" to listOf("ArticleContent", "QuickMeaningSession", "QuickText", "ReaderContent", "ReaderSession", "ReaderText"),
    "review" to listOf("AnswerCheck", "DueFormat", "Fsrs", "Reencounter", "ReviewRepo", "WordSlots"),
    "settings" to listOf("GlossSettings"),
    "sources" to listOf("ArticleExtraction", "FaviconLinks", "RssFetcher", "SourceCatalog", "SourcesPlatform", "TextDoc", "TextUtil", "TodayRepository"),
    "home" to listOf("HomeLogic"),
    "update" to listOf("UpdateLogic"),
    "vocab" to listOf("AutoPick", "CardForms", "VocabCsv", "VocabFile"),
    // 책: 저장·모델·받기(EPUB)·읽기 내용. Compose 꾸밈은 안드로이드 BookDecorations.kt, 플랫폼 초기화는 BooksAndroid.kt.
    "books" to listOf("BookCatalog", "BookLibrary", "BookModels", "BookReaderContent", "BookSources", "BookStore", "BookText", "EpubParser", "ReadingProgress"),
    "books/bible" to listOf("Bible", "BibleNotes", "BibleText"),
)
// 안드로이드 단위 테스트 중 플랫폼 독립인 것도 PC에서 같이 돌린다(같은 로직을 PC 빌드로 한 번 더 확인).
val sharedTests = mapOf(
    "ai" to listOf("AnalysisProtocolTest", "SentenceSplitterTest", "WordFrequencyTest"),
    "codex" to listOf("ModelCatalogTest"),
    "data" to listOf("DocKeyTest", "GlossSchemaTest", "TestDb"),
    "dict" to listOf("OfflineWordTest"),
    "reader" to listOf("QuickMeaningSessionTest", "QuickTextTest", "ReaderTextTest"),
    "review" to listOf("AnswerCheckTest", "DueFormatTest", "FsrsTest", "WordSlotsTest"),
    "vocab" to listOf("AutoPickTest", "VocabCsvTest", "VocabCsvGuardTest", "VocabFileTest"),
    "books" to listOf("BookTextTest", "EpubParserTest", "ReadingProgressTest"),
    "books/bible" to listOf("BibleNotesTest", "BibleTextTest"),
    "sources" to listOf("ExtractionTest", "RssFetcherTest", "TextDocTest", "TodayPickerTest"),
    "home" to listOf("HomeLogicTest"),
)

kotlin {
    jvmToolchain(17)
    sourceSets.main {
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("io/github/manig235/gloss/desktop/**")
        shared.forEach { (pkg, files) -> files.forEach { kotlin.include("io/github/manig235/gloss/${if (pkg.isEmpty()) "" else "$pkg/"}$it.kt") } }
        // 안드로이드 debug의 샘플 기사(직접 쓴 가상 뉴스)와 그 분석기: 로그인 전에도 읽기 화면을 그대로 써 볼 수 있게.
        kotlin.srcDir("../app/src/debug/java")
        kotlin.include("io/github/manig235/gloss/reader/SampleArticle.kt")
    }
    sourceSets.test {
        kotlin.srcDir("../app/src/test/java")
        kotlin.include("io/github/manig235/gloss/desktop/**")
        sharedTests.forEach { (pkg, files) -> files.forEach { kotlin.include("io/github/manig235/gloss/$pkg/$it.kt") } }
    }
}

sourceSets.main {
    // 흔한 단어 목록(WordFrequency)과 폰 안 사전(dict/)을 안드로이드와 같은 파일로 클래스패스에 싣는다.
    resources.srcDir("../app/src/main/resources")
    resources.srcDir("../app/src/main/assets")
}
// 공유 단위 테스트의 자료(RSS 예시 피드 등).
sourceSets.test { resources.srcDir("../app/src/test/resources") }
tasks.processResources {
    // assets 중 사전·성경(bible/, Bible.init이 클래스패스에서 읽는다)·Readability(앱 안 브라우저 본문 추출). 인증서는 넣지 않는다.
    exclude("cacert.pem", "codex-version.txt")
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.1")
    implementation("org.json:json:20240303")
    // RSS 파서(XmlPullParser): 안드로이드 기기·단위 테스트와 같은 kxml2.
    implementation("net.sf.kxml:kxml2:2.3.0")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
    // EPUB 파싱(EpubParser)의 XmlPullParser — 안드로이드 기기·단위 테스트와 같은 kxml2.
    implementation("net.sf.kxml:kxml2:2.3.0")
    // Windows DPAPI(로그인 토큰 암호화). 다른 OS에서는 불리지 않는다.
    implementation("net.java.dev.jna:jna-platform:5.17.0")
    testImplementation(kotlin("test-junit"))
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
}

application { mainClass.set("io.github.manig235.gloss.desktop.BridgeMainKt") }

tasks.jar {
    manifest { attributes("Implementation-Title" to "Gloss", "Implementation-Version" to project.version) }
}

// Linux에서도 만든다: Windows ZIP·Mac 앱은 jpackage 없이 이 lib 폴더 + 동봉 JRE로 조립한다.
val runtimeArtifactGroups = providers.provider {
    configurations.runtimeClasspath.get().incoming.artifacts.artifacts.associate {
        it.file to (it.id.componentIdentifier as? ModuleComponentIdentifier)?.group
    }
}
tasks.register<Sync>("stageLib") {
    description = "UI 셸이 실행할 jar와 의존성을 build/stage/lib에 모은다(개발 실행·패키징 공통)."
    dependsOn(tasks.jar)
    into(layout.buildDirectory.dir("stage/lib"))
    from(tasks.jar)
    from(configurations.runtimeClasspath) {
        eachFile { runtimeArtifactGroups.get()[file]?.let { group -> name = "$group-$name" } }
    }
}

tasks.test {
    systemProperty("java.awt.headless", "true")
    // Graph·CodexRuntime이 전역 객체라 테스트 클래스마다 새 JVM.
    forkEvery = 1
    systemProperty("gloss.test.home", projectDir.path)
    // 공유 테스트(성경 자산 등)가 안드로이드처럼 app/ 기준 상대 경로를 쓴다.
    workingDir = file("../app")
    testLogging { events("failed", "skipped"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

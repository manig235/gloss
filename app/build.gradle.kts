import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// etl-android와 같은 방식: 체크섬을 확인한 공식 Codex 바이너리를 그대로 두고,
// helper 이름만 같은 길이로 바꾼 사본을 generated jni에 만든다(scripts/prepare-codex-runtime.py).
val privateCodexRuntime = layout.buildDirectory.dir("generated/privateCodexRuntime")
val preparePrivateCodexRuntime by tasks.registering(Exec::class) {
    val upstream = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a")
    val script = rootProject.layout.projectDirectory.file("scripts/prepare-codex-runtime.py")
    inputs.file(script)
    inputs.file(upstream.file("libcodex.so"))
    inputs.file(upstream.file("libcodex-code-mode-host.so"))
    outputs.dir(privateCodexRuntime)
    commandLine("python3", "-I", script.asFile.absolutePath,
        "--codex", upstream.file("libcodex.so").asFile.absolutePath,
        "--host", upstream.file("libcodex-code-mode-host.so").asFile.absolutePath,
        "--destination", privateCodexRuntime.get().dir("jni/arm64-v8a").asFile.absolutePath,
        "--metadata", privateCodexRuntime.get().file("assets/codex-runtime.json").asFile.absolutePath,
        "--android-only")
}

// release 서명 키: 저장소 밖 ~/.android/gloss-release.properties (storeFile, storePassword, keyAlias, keyPassword).
val releaseSigningFile: File = file(
    (findProperty("gloss.signing.props") as String?)
        ?: System.getenv("GLOSS_SIGNING_PROPS")
        ?: "${System.getProperty("user.home")}/.android/gloss-release.properties"
)
val releaseSigning: Properties? = releaseSigningFile.takeIf { it.isFile }?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

// 배너 광고(Google AdMob): 기본 꺼짐. 켜는 법·조건은 docs/ads.md.
// 끄면 src/noads(아무것도 그리지 않음)만 들어가 광고 SDK·광고 ID 권한이 APK에 전혀 없다. 켜면 src/ads + SDK.
val adsEnabled = (findProperty("gloss.ads") as String?) == "true"
val admobAppId = (findProperty("gloss.admob.appId") as String?).orEmpty().trim()
val admobBannerId = (findProperty("gloss.admob.bannerId") as String?).orEmpty().trim()
// Google이 공개한 테스트 ID. 개발용(debug) 빌드는 늘 이것을 쓴다(개발 중 실제 광고를 보거나 누르면 계정이 정지될 수 있다).
val admobTestAppId = "ca-app-pub-3940256099942544~3347511713"
val admobTestBannerId = "ca-app-pub-3940256099942544/9214589741"

android {
    namespace = "io.github.manig235.gloss"
    sourceSets.getByName("main") {
        jniLibs.setSrcDirs(listOf(privateCodexRuntime.map { it.dir("jni") }))
        assets.srcDir(privateCodexRuntime.map { it.dir("assets") })
        java.srcDir(if (adsEnabled) "src/ads/java" else "src/noads/java")
    }
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.manig235.gloss"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "0.2.2"
        // 병렬 개발 중 같은 폰에 여러 사본을 나란히 설치하려고 -Pgloss.idSuffix=reader 처럼 접미사를 붙인다.
        val idSuffix = (findProperty("gloss.idSuffix") as String?).orEmpty()
        if (idSuffix.isNotEmpty()) applicationIdSuffix = ".$idSuffix"
        resValue("string", "app_name", if (idSuffix.isEmpty()) "Gloss" else "Gloss·$idSuffix")
        ndk { abiFilters += "arm64-v8a" }
    }

    signingConfigs {
        if (releaseSigning != null) {
            create("release") {
                storeFile = file(releaseSigning.getProperty("storeFile"))
                storePassword = releaseSigning.getProperty("storePassword")
                keyAlias = releaseSigning.getProperty("keyAlias")
                keyPassword = releaseSigning.getProperty("keyPassword")
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        // 개발용(debug) 빌드도 같은 키로 서명한다(키가 있을 때): 배포본 위에 개발 빌드를, 개발 빌드 위에 배포본을 지우지 않고 설치할 수 있다.
        debug {
            signingConfigs.findByName("release")?.let { signingConfig = it }
            manifestPlaceholders["admobAppId"] = if (adsEnabled) admobTestAppId else ""
            buildConfigField("String", "ADMOB_BANNER_ID", "\"${if (adsEnabled) admobTestBannerId else ""}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
            manifestPlaceholders["admobAppId"] = if (adsEnabled) admobAppId else ""
            buildConfigField("String", "ADMOB_BANNER_ID", "\"${if (adsEnabled) admobBannerId else ""}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        resValues = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // 설치 시 libcodex.so를 nativeLibraryDir에 실제 파일로 풀어 둔다(ProcessBuilder로 직접 실행).
            useLegacyPackaging = true
            keepDebugSymbols += "**/libcodex.so"
            keepDebugSymbols += "**/libcodex-modehost.so"
        }
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

tasks.named("preBuild") { dependsOn(preparePrivateCodexRuntime) }

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// 플랫폼 독립 UI 상태 클래스(@Immutable 없이 PC와 공유)를 Compose에 안정 타입으로 알린다.
composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    // Montage(Wanted 디자인 시스템, MIT, Jetpack Compose). 모든 화면은 Montage 컴포넌트·토큰으로 만든다.
    implementation("com.github.wanteddev:montage-android:v4.0.3")
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.9")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.1")
    if (adsEnabled) {
        // 배너 광고(gloss.ads=true일 때만): Google Mobile Ads SDK + 동의 창(UMP, 유럽 등 동의가 필요한 지역).
        implementation("com.google.android.gms:play-services-ads:25.5.0")
        implementation("com.google.android.ump:user-messaging-platform:4.0.0")
    }
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.1")
    // RSS 파서 단위 테스트용 XmlPullParser 구현(안드로이드 기기에 들어 있는 것과 같은 kxml2).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    // DB 마이그레이션 단위 테스트(GlossSchema SQL을 실제 SQLite로 돌려 본다).
    testImplementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

gradle.taskGraph.whenReady {
    val needsRelease = allTasks.any { it.project == project && it.name in setOf("packageRelease", "packageReleaseBundle", "signReleaseBundle") }
    if (needsRelease && releaseSigning == null) {
        throw GradleException("Release signing config not found: ${releaseSigningFile.path}")
    }
    // 광고를 켠 배포본에 테스트 ID나 빈 ID가 들어가지 않게 막는다.
    if (needsRelease && adsEnabled && (!admobAppId.startsWith("ca-app-pub-") || !admobBannerId.startsWith("ca-app-pub-") ||
            admobAppId == admobTestAppId || admobBannerId == admobTestBannerId)) {
        throw GradleException("gloss.ads=true인 배포 빌드에는 실제 gloss.admob.appId·gloss.admob.bannerId가 필요해요(docs/ads.md)")
    }
}

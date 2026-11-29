pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Montage(Wanted 디자인 시스템)는 JitPack으로만 배포된다. 이 그룹으로 범위를 좁힌다.
        maven {
            url = uri("https://jitpack.io")
            content { includeGroup("com.github.wanteddev") }
        }
    }
}
rootProject.name = "gloss"
include(":app")

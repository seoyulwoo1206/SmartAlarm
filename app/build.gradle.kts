plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.smartalarm.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.smartalarm.app"
        minSdk = 26
        targetSdk = 36
        // 버전 = 공개 저장소 릴리스 태그(날짜, 같은 날 두 번째는 -2). 릴리스할 때 gradle.properties의 appVersionTag를 먼저 올린다.
        // 앱은 이 값과 GitHub 최신 릴리스 태그를 비교해 새 버전 알림을 띄운다(update/UpdateChecker).
        val versionTag = providers.gradleProperty("appVersionTag").getOrElse("2026-11-24")
        val tagParts = versionTag.split("-").map { it.toInt() }
        versionCode = (tagParts[0] * 10000 + tagParts[1] * 100 + tagParts[2]) * 10 + (tagParts.getOrNull(3) ?: 1)
        versionName = versionTag
        buildConfigField("String", "RELEASE_TAG", "\"$versionTag\"")

        // Spotify 플레이리스트 알람용(선택). 개발자 대시보드에서 받은 Client ID를 gradle.properties에 넣는다.
        // 비어 있으면 Spotify 기능만 꺼지고 나머지는 그대로 동작한다.
        val spotifyClientId = providers.gradleProperty("spotifyClientId").getOrElse("")
        buildConfigField("String", "SPOTIFY_CLIENT_ID", "\"$spotifyClientId\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // 개인용 앱이라 스토어에 올리지 않는다. 매일 쓰는 폰에는 빠른 release 빌드를
            // 개발용 서명 키로 서명해 바로 설치한다(.\gradlew.bat installRelease).
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    // Spotify 앱 조종(App Remote SDK). Spotify가 Maven에 올리지 않아 GitHub에서 받은 파일을 libs에 둔다.
    implementation(files("libs/spotify-app-remote-release-0.8.0.aar"))
    implementation(libs.gson) // App Remote SDK가 Spotify 앱과 주고받는 데이터를 읽는 데 필요

    testImplementation(libs.junit)
}

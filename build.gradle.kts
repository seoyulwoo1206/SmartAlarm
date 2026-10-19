plugins {
    alias(libs.plugins.android.application) apply false
    // AGP 9는 Kotlin을 내장 지원한다. 여기서는 Kotlin 버전만 고정하고 모듈에 직접 적용하지 않는다.
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
}

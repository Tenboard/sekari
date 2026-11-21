plugins {
    id("sekari.android.library")
    id("sekari.android.hilt")
}

android {
    namespace = "io.github.sekari.domain"
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(project(":core:data"))

    testImplementation(libs.junit)
}

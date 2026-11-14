plugins {
    id("sekari.android.library")
    id("sekari.android.compose")
}

android {
    namespace = "io.github.sekari.ui"
}

dependencies {
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.coil.compose)
}

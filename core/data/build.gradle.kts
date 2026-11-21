plugins {
    id("sekari.android.library")
    id("sekari.android.room")
    id("sekari.android.hilt")
}

android {
    namespace = "io.github.sekari.data"
    testFixtures.enable = true

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp.client)
    implementation(libs.jsoup)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testFixturesImplementation(libs.androidx.room.runtime)
    testFixturesImplementation(libs.okhttp.mockwebserver)
    testFixturesImplementation(libs.okhttp.tls)
    androidTestImplementation(libs.androidx.room.testing)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core.ktx)
}

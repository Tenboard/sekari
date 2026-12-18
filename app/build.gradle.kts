import com.android.build.api.variant.SigningConfigInfo
import release.GenerateReleaseMetadataTask
import java.security.KeyStore

plugins {
    id("sekari.android.application")
    id("sekari.android.compose")
    id("sekari.android.hilt")
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.sekari"
    buildFeatures {
        buildConfig = true
    }

    defaultConfig {
        applicationId = "io.github.sekari"
        targetSdk = 37
        versionCode = providers.gradleProperty("sekari.versionCode").get().toInt()
        versionName = providers.gradleProperty("sekari.versionName").get()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val keystorePath = providers.environmentVariable("SEKARI_KEYSTORE_PATH")
        if (!keystorePath.isPresent) return@onVariants

        val projectRoot = rootDir
        val environment = providers
        val signing = keystorePath.map { path ->
            SigningConfigInfo(
                storeFile = projectRoot.resolve(path),
                storePassword = environment.environmentVariable("SEKARI_STORE_PASSWORD").get(),
                keyAlias = environment.environmentVariable("SEKARI_KEY_ALIAS").get(),
                keyPassword = environment.environmentVariable("SEKARI_KEY_PASSWORD").get(),
                storeType = KeyStore.getDefaultType(),
            )
        }
        variant.signingConfig.from(signing)
    }
}

tasks.register<GenerateReleaseMetadataTask>("generateReleaseMetadata") {
    group = "release"
    description = "Generate update.json from the signed APK and its verification reports."

    val work = layout.projectDirectory.dir(providers.environmentVariable("RUNNER_TEMP"))
    tag.set(providers.environmentVariable("GITHUB_REF_NAME"))
    expectedCertificateSha256.set(providers.environmentVariable("SEKARI_CERT_SHA256"))
    certificateOutput.set(providers.fileContents(work.map { it.file("certificate.txt") }).asText)
    badging.set(providers.fileContents(work.map { it.file("badging.txt") }).asText)
    previousUpdateJson.set(providers.fileContents(work.map { it.file("previous.json") }).asText)
    apk.set(work.map { it.file("sekari.apk") })
    notesDirectory.set(rootProject.layout.projectDirectory.dir("releases"))
    outputFile.set(work.map { it.file("update.json") })
}

dependencies {
    implementation(project(":core:data"))
    implementation(project(":core:domain"))
    implementation(project(":core:ui"))
    implementation(project(":feature:library"))
    implementation(project(":feature:settings"))

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.kotlinx.serialization.core)
    testImplementation(libs.junit)

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)

    debugImplementation(libs.androidx.compose.ui.tooling)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

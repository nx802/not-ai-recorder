plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// 署名の鍵は環境変数で渡す（docs/design.md「署名とビルド」）。
// 4つそろえばその鍵、1つも無ければ既定の debug 鍵、一部だけなら失敗にする。
val signingEnvNames = listOf("ZR_KEYSTORE", "ZR_KEYSTORE_PASSWORD", "ZR_KEY_ALIAS", "ZR_KEY_PASSWORD")
val signingEnv = signingEnvNames.associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotEmpty) }
val hasReleaseKey = signingEnv.values.all { it != null }
if (!hasReleaseKey && signingEnv.values.any { it != null }) {
    val missing = signingEnv.filterValues { it == null }.keys
    throw GradleException("署名の環境変数が足りません: ${missing.joinToString()}")
}

android {
    namespace = "io.github.nx802.zenchordrecorder"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.nx802.zenchordrecorder"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("app") {
                storeFile = file(signingEnv.getValue("ZR_KEYSTORE")!!)
                storePassword = signingEnv.getValue("ZR_KEYSTORE_PASSWORD")
                keyAlias = signingEnv.getValue("ZR_KEY_ALIAS")
                keyPassword = signingEnv.getValue("ZR_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        val key = if (hasReleaseKey) signingConfigs.getByName("app") else signingConfigs.getByName("debug")
        debug {
            signingConfig = key
        }
        release {
            signingConfig = key
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.core)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "256m"
}

// 権限のテスト（ManifestPermissionsTest）に release のマージ後のマニフェストを渡す
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val manifest = variant.artifacts.get(com.android.build.api.artifact.SingleArtifact.MERGED_MANIFEST)
        tasks.withType<Test>().configureEach {
            inputs.file(manifest).withPropertyName("releaseMergedManifest")
            jvmArgumentProviders.add(CommandLineArgumentProvider { listOf("-Dzr.releaseManifest=${manifest.get().asFile.absolutePath}") })
        }
    }
}

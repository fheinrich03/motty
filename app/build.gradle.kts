plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.motty"
    // Compose 1.13 needs compile SDK 37.1 or later
    compileSdk = 37
    compileSdkMinor = 2
    // Same NDK as libghostty-vt (native/build-libghostty-vt.sh); preinstalled on GitHub runners
    ndkVersion = "29.0.14206865"

    defaultConfig {
        applicationId = "dev.motty"
        minSdk = 26
        targetSdk = 37
        // CI sets both per run (see .github/workflows/ci.yml): the run number, so every build
        // installs over the one before, and the release tag the build is published under.
        versionCode = providers.environmentVariable("MOTTY_VERSION_CODE").orNull?.toInt() ?: 1
        versionName = providers.environmentVariable("MOTTY_VERSION_NAME").orNull ?: "dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            // Keep in sync with ABIS in native/build-libghostty-vt.sh
            abiFilters += setOf("arm64-v8a", "x86_64")
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.5"
        }
    }

    signingConfigs {
        // CI signs snapshot builds with one fixed key so each snapshot installs over the last.
        // Without the variables (local builds, fork PRs) the default debug key is used.
        providers.environmentVariable("MOTTY_SIGNING_KEYSTORE").orNull?.let { keystore ->
            create("snapshot") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("MOTTY_SIGNING_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("MOTTY_SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("MOTTY_SIGNING_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        debug {
            signingConfigs.findByName("snapshot")?.let { signingConfig = it }
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("main") {
            // mosh-client and its terminfo, from native/mosh/fetch-mosh-client.sh
            jniLibs.directories.add("../native/out/mosh/jniLibs")
            assets.directories.add("../native/out/mosh/assets")
        }
    }

    packaging {
        jniLibs {
            // Extract native libs on install: mosh-client is executed from nativeLibraryDir
            useLegacyPackaging = true
        }
        resources {
            // Duplicated by the Bouncy Castle jars (multi-release OSGi manifests, license)
            excludes += setOf("META-INF/versions/*/OSGI-INF/MANIFEST.MF")
            pickFirsts += setOf("META-INF/LICENSE.md")
        }
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.sshj)
    // sshj only declares these at runtime, but motty uses Bouncy Castle directly
    implementation(libs.bouncycastle.prov)
    // Lets sshj decrypt passphrase-protected keys in the legacy PEM format
    implementation(libs.bouncycastle.pkix)
    implementation(libs.slf4j.api)
    // Agent push: UnifiedPush receiver and the background fetch of event details
    implementation(libs.unifiedpush.connector)
    implementation(libs.androidx.work.runtime.ktx)
    // Pair with a QR code: the camera scanner (ZXing, no Play Services)
    implementation(libs.zxing.android.embedded)
    debugImplementation(libs.androidx.compose.ui.tooling)
    // Hosts the activity that createComposeRule() starts in instrumented UI tests
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // JVM unit tests (app/src/test): the model download and the dictation rules, no device needed
    testImplementation(libs.junit)
    androidTestImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

/** Copies LICENSE and THIRD_PARTY_NOTICES.md into the APK's assets, for the licenses screen. */
abstract class LicenseAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val licenses: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outputDir.get().asFile.resolve("licenses")
        dir.deleteRecursively()
        dir.mkdirs()
        licenses.forEach { it.copyTo(dir.resolve(it.name)) }
    }
}

val licenseAssets = tasks.register<LicenseAssets>("licenseAssets") {
    licenses.from(rootProject.file("LICENSE"), rootProject.file("THIRD_PARTY_NOTICES.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(licenseAssets, LicenseAssets::outputDir)
    }
}

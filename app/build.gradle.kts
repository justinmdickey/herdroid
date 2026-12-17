import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.roborazzi)
}

// Set only by the release workflow (a temp file decoded from a secret). Absent locally and in PR CI -> release is unsigned.
val releaseKeystore: String? = System.getenv("ANDROID_KEYSTORE_FILE")

android {
    namespace = "dev.dickey.herdroid"
    // 37.1 is required by compose 1.13 / core 1.19 / lifecycle 2.11 / navigation 2.10.
    compileSdk { version = release(37) { minorApiLevel = 1 } }

    defaultConfig {
        applicationId = "dev.dickey.herdroid"
        minSdk = 29
        targetSdk = 37
        // The release workflow passes these from the git tag: -PversionName=1.2.3 -PversionCode=10203
        versionName = (findProperty("versionName") as String?) ?: "0.0.0-dev"
        versionCode = ((findProperty("versionCode") as String?) ?: "1").toInt()
    }

    signingConfigs {
        create("release") {
            if (releaseKeystore != null) {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            resValue("string", "app_name", "Herdroid (debug)")
            buildConfigField("String", "UPDATER_URL", "\"${(findProperty("updaterUrl") as String?) ?: ""}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            resValue("string", "app_name", "Herdroid")
            buildConfigField("String", "UPDATER_URL", "\"\"")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release").takeIf { releaseKeystore != null }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    packaging {
        resources {
            // BouncyCastle and JSch ship multi-release and licence metadata that collide.
            excludes += setOf("META-INF/versions/**", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "1g"
                // One JVM keeps CI within its memory. scripts/docker-gradle.sh passes more.
                it.maxParallelForks = (project.findProperty("testForks") as String?)?.toInt() ?: 1
                // Tests that read the repo itself (RepoHygieneTest, ReleaseNotesTest, screenshots). Without this Gradle would call
                // the tests up to date, or take the result from its cache, after a change to one of these files.
                it.inputs.files(
                    rootProject.fileTree(rootDir) {
                        include("*.md", "*.kts", "gradle.properties", ".github/**", "ci/**", "scripts/**")
                        include("app/*.kts", "app/*.pro", "app/src/**")
                    },
                ).withPropertyName("repoFiles").withPathSensitivity(PathSensitivity.RELATIVE)
                // CI can run the heavy Robolectric screens apart from the logic tests (-PtestGroup=ui|logic).
                when (project.findProperty("testGroup")) {
                    "ui" -> it.filter.includeTestsMatching("dev.dickey.herdroid.ui.*")
                    "logic" -> it.filter.excludeTestsMatching("dev.dickey.herdroid.ui.*")
                }
            }
        }
    }
}

// RELEASE_NOTES.md at the repo root is the only copy; the build puts it into the APK's assets.
abstract class CopyReleaseNotes : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val source: RegularFileProperty
    @get:OutputDirectory abstract val outDir: DirectoryProperty
    @TaskAction fun run() {
        val dir = outDir.get().asFile
        dir.mkdirs()
        source.get().asFile.copyTo(File(dir, "RELEASE_NOTES.md"), overwrite = true)
    }
}
val copyReleaseNotes = tasks.register<CopyReleaseNotes>("copyReleaseNotes") {
    source.set(rootProject.layout.projectDirectory.file("RELEASE_NOTES.md"))
}
androidComponents {
    onVariants { variant -> variant.sources.assets?.addGeneratedSourceDirectory(copyReleaseNotes, CopyReleaseNotes::outDir) }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.glance.appwidget)
    implementation(libs.work.runtime.ktx)   // pin Glance's WorkManager to the catalog version
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    // SSH: JSch (mwiede fork) for exec channels and, later, direct-streamlocal; BouncyCastle for Ed25519 and X25519 on old Android.
    implementation(libs.jsch)
    implementation(libs.bouncycastle)

    // Live terminal: ConnectBot's Compose terminal view (libvterm over JNI), Apache-2.0.
    implementation(libs.termlib)

    // Chat view: the agent's markdown (code blocks, lists, tables, links) drawn in Compose Material 3.
    implementation(libs.markdown.renderer.m3)

    testImplementation(libs.junit)
    testImplementation(libs.okhttp.mockwebserver3)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

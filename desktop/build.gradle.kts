import org.jetbrains.compose.desktop.application.dsl.TargetFormat

// The macOS app. It compiles the shared code of the Android app (app/src/main/java) with
// Compose for Desktop, plus its own platform layer in src/main/kotlin.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

val manifestUrl: String = providers.gradleProperty("libraryManifestUrl").getOrElse("")
val librarySchema: String = providers.gradleProperty("librarySchema").getOrElse("1")
// The version shown in Finder; macOS needs MAJOR.MINOR.PATCH with MAJOR > 0.
val appVersion: String = providers.gradleProperty("desktopVersion").getOrElse("1.0.0")

// BuildInfo.kt: what BuildConfig holds on Android.
val generateBuildInfo by tasks.registering {
    val out = layout.buildDirectory.dir("generated/buildinfo")
    inputs.property("manifestUrl", manifestUrl)
    inputs.property("librarySchema", librarySchema)
    inputs.property("appVersion", appVersion)
    outputs.dir(out)
    doLast {
        val f = out.get().file("app/religionreader/platform/BuildInfo.kt").asFile
        f.parentFile.mkdirs()
        f.writeText(
            """
            |package app.religionreader.platform
            |
            |internal object BuildInfo {
            |    const val LIBRARY_MANIFEST_URL = "$manifestUrl"
            |    const val SUPPORTED_SCHEMA = $librarySchema
            |    const val VERSION = "$appVersion"
            |}
            |""".trimMargin(),
        )
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    sourceSets["main"].kotlin.srcDir("../app/src/main/java")
    sourceSets["main"].kotlin.srcDir(generateBuildInfo)
}

sourceSets["main"].resources.srcDir("../app/src/main/res/font")   // noto_sans_cuneiform.ttf
sourceSets["main"].resources.srcDir("icon")                       // icon.png (window and Dock)

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.jb.navigation.compose)
    implementation(libs.jb.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.sqlite.jdbc)
    implementation(libs.org.json)
}

compose.desktop {
    application {
        mainClass = "app.religionreader.MainKt"
        jvmArgs += listOf("-Xmx2g", "-Dapple.awt.application.appearance=system")

        nativeDistributions {
            targetFormats(TargetFormat.Dmg)
            packageName = "World Religion Reader"
            packageVersion = appVersion
            description = "Ancient Near Eastern texts in their original languages"
            vendor = "World Religion Reader"
            // The JDK modules the app uses, beyond java.base and java.desktop.
            modules("java.sql", "java.naming", "jdk.crypto.ec", "jdk.unsupported", "jdk.accessibility")

            macOS {
                bundleID = "app.religionreader.desktop"
                appCategory = "public.app-category.education"
                iconFile.set(project.file("icon/icon.icns"))
                // religionreader:// links (from Ancient Maps and other apps) open in this app.
                infoPlist {
                    extraKeysRawXml = """
                        <key>CFBundleURLTypes</key>
                        <array>
                            <dict>
                                <key>CFBundleURLName</key>
                                <string>app.religionreader</string>
                                <key>CFBundleURLSchemes</key>
                                <array><string>religionreader</string></array>
                            </dict>
                        </array>
                    """.trimIndent()
                }
            }
        }
    }
}

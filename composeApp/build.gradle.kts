import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// FFmpeg natives for the OS being built on, like compose.desktop.currentOs: installers are built per OS.
val ffmpegPlatform: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = if (System.getProperty("os.arch") in setOf("aarch64", "arm64")) "arm64" else "x86_64"
    when {
        os.contains("mac") -> "macosx-$arch"
        // No Windows ARM build is published.
        os.contains("windows") -> "windows-x86_64"
        else -> "linux-$arch"
    }
}

kotlin {
    jvm("desktop")
    
    sourceSets {
        val desktopMain by getting
        val desktopTest by getting
        
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.components.uiToolingPreview)
            implementation(libs.androidx.lifecycle.viewmodel)
            implementation(libs.androidx.lifecycle.runtime.compose)
        }
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.kotlinx.coroutines.swing)
            implementation("com.fasterxml.jackson.dataformat:jackson-dataformat-xml:2.18.2")
            implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.18.2")
            implementation(libs.ffmpeg)
            implementation(libs.javacpp)
            runtimeOnly("org.bytedeco:ffmpeg:${libs.versions.ffmpeg.get()}:$ffmpegPlatform")
            runtimeOnly("org.bytedeco:javacpp:${libs.versions.javacpp.get()}:$ffmpegPlatform")
            runtimeOnly("org.jetbrains.skiko:skiko-awt-runtime-macos-arm64:0.9.3")
        }
        desktopTest.dependencies {
            implementation(libs.kotlin.test.junit)
            // Compose UI test harness — used to prove that advancing the playhead does not
            // recompose the wave details screen or its knobs.
            implementation(compose.desktop.uiTestJUnit4)
        }
    }
}

compose.desktop {
    application {
        mainClass = "org.xebia.spdmanager.AppKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "org.xebia.spdmanager"
            packageVersion = "1.0.0"
        }
    }
}

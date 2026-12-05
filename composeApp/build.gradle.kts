import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(17)
    jvm("desktop")

    sourceSets {
        val desktopMain by getting

        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        desktopMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
            implementation(libs.jna)
            implementation(libs.jna.platform)
        }
    }
}

compose.desktop {
    application {
        mainClass = "com.mntzion.recorder.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "Mntzion Recorder"
            packageVersion = "1.0.0"
            description = "Screen and camera recorder with system sound"
            vendor = "Mntzion"
            modules("jdk.unsupported")
            // ffmpeg.exe lives in resources/windows-x64 and ships inside the app.
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            windows {
                iconFile.set(project.file("icons/app.ico"))
                menu = true
                shortcut = true
                perUserInstall = true
                upgradeUuid = "7c0d9d0e-5b0e-4a4f-9d7a-1f6a2f0e9c31"
            }
        }
    }
}

// The end-to-end check records the real screen and plays a quiet tone, so it only runs on request.
tasks.register<JavaExec>("selfTest") {
    group = "verification"
    description = "Records a few seconds on this machine and checks sound and sync."
    val compilation = kotlin.jvm("desktop").compilations.getByName("test")
    dependsOn(compilation.compileTaskProvider)
    classpath(compilation.output.allOutputs, compilation.runtimeDependencyFiles)
    mainClass.set("com.mntzion.recorder.SelfTestKt")
    systemProperty("compose.application.resources.dir", file("resources/windows-x64").absolutePath)
    args = (project.findProperty("selfTestArgs") as String?)?.split(" ") ?: emptyList()
}

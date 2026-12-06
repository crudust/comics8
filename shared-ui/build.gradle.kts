import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.gradle.process.ExecOperations
import java.io.File
import javax.inject.Inject

abstract class CompileMacosAvifNativeTask : DefaultTask() {
    @get:Inject
    abstract val execOperations: ExecOperations

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sourceFile: RegularFileProperty

    @get:Input
    abstract val targetArch: Property<String>

    @get:Input
    abstract val javaHomePath: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun compile() {
        val arch = targetArch.get()
        val outLibDir = File(outputDir.get().asFile, "native/macos-$arch")
        outLibDir.mkdirs()
        val outLib = File(outLibDir, "libcomics8_avif.dylib")
        val jHome = javaHomePath.get()
        val clangArch = if (arch == "x64") "x86_64" else arch
        execOperations.exec {
            commandLine(
                "clang",
                "-arch", clangArch,
                "-dynamiclib",
                "-O2",
                "-fPIC",
                "-Wall",
                "-Werror",
                "-I$jHome/include",
                "-I$jHome/include/darwin",
                "-framework", "ImageIO",
                "-framework", "CoreGraphics",
                "-framework", "CoreFoundation",
                "-o", outLib.absolutePath,
                sourceFile.get().asFile.absolutePath,
            )
        }
    }
}

val isMacOsHost = System.getProperty("os.name").orEmpty().lowercase().contains("mac")
val hostMacArch = when (System.getProperty("os.arch").orEmpty().lowercase()) {
    "aarch64", "arm64" -> "arm64"
    "x86_64", "amd64" -> "x64"
    else -> System.getProperty("os.arch").orEmpty().lowercase()
}

val compileMacosAvifNative = if (isMacOsHost) {
    tasks.register<CompileMacosAvifNativeTask>("compileMacosAvifNative") {
        sourceFile.set(layout.projectDirectory.file("src/desktopMain/native/macos/comics8_avif_macos.c"))
        targetArch.set(hostMacArch)
        javaHomePath.set(providers.systemProperty("java.home"))
        outputDir.set(layout.buildDirectory.dir("generated/native-resources"))
    }
} else {
    null
}

val desktopOnly =
    providers.gradleProperty("comics8.desktopOnly").orNull == "true" ||
        System.getenv("COMICS8_DESKTOP_ONLY") == "1" ||
        !rootProject.file("app").isDirectory

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

if (!desktopOnly) {
    apply(plugin = "com.android.kotlin.multiplatform.library")
}

kotlin {
    jvmToolchain(17)

    jvm("desktop")

    if (!desktopOnly) {
        extensions.configure<KotlinMultiplatformAndroidLibraryTarget>("androidLibrary") {
            namespace = "com.comics8.shared.ui"
            compileSdk = 37
            minSdk = 26
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.ui)
            implementation(libs.compose.multiplatform.material3)
            implementation(libs.compose.multiplatform.icons)
            api(libs.coil.compose)
        }

        val commonJvmMain = create("commonJvmMain") {
            dependsOn(commonMain.get())
            dependencies {
                api(project(":core"))
                api(libs.coil.network.okhttp)
            }
        }

        named("desktopMain") {
            dependsOn(commonJvmMain)
            if (compileMacosAvifNative != null) {
                resources.srcDir(compileMacosAvifNative.map { it.outputDir })
            }
        }

        if (!desktopOnly) {
            named("androidMain") {
                dependsOn(commonJvmMain)
                dependencies {
                    implementation(libs.activity.compose)
                }
            }
        }

        named("desktopTest") {
            dependencies {
                implementation(compose.desktop.currentOs)
                implementation(libs.junit)
                implementation(libs.truth)
                implementation(libs.guava)
            }
        }
    }
}

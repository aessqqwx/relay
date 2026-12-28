plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val liveOnly = providers.gradleProperty("liveOnly").orNull.toBoolean()
val uiChecks = providers.gradleProperty("uiChecks").orNull.toBoolean()
android {
    namespace = "app.relay"
    compileSdk = 35
    ndkVersion = "28.0.13004108"
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "app.relay"
        minSdk = 31
        targetSdk = 35
        versionCode = 10
        versionName = "1.7.0"
        ndk { abiFilters += "arm64-v8a" }
        buildConfigField("boolean", "PRACTICE", (!liveOnly).toString())
    }

    androidResources { noCompress += "bin" }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    if (uiChecks) {
        require(!liveOnly) { "UI walkthroughs require the complete Relay app" }
        sourceSets.getByName("test").java.srcDir("src/uiTest/java")
        testOptions.unitTests.isIncludeAndroidResources = true
    }
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

abstract class RelayNative : DefaultTask() {
    @get:OutputDirectory abstract val libs: DirectoryProperty
}

androidComponents.onVariants { variant ->
    val name = variant.name
    val sdk = androidComponents.sdkComponents.sdkDirectory
    val rust = rootProject.file("native")
    val buildRoot = layout.buildDirectory
    val kind = if (liveOnly) "live" else "full"
    val nativeBuild = tasks.register<RelayNative>("buildRelay" + name.replaceFirstChar { it.uppercase() }) {
        inputs.dir(rust.resolve("src"))
        inputs.files(rust.resolve("Cargo.lock"), rust.resolve("Cargo.toml"), rust.resolve("rust-toolchain.toml"))
        inputs.property("liveOnly", liveOnly)
        libs.set(buildRoot.dir("generated/relay14/$kind/$name"))
        doLast {
            val sdkDir = sdk.get().asFile
            val ndkBin = sdkDir.resolve("ndk/28.0.13004108/toolchains/llvm/prebuilt/linux-x86_64/bin")
            val target = "aarch64-linux-android"
            val output = libs.get().asFile.resolve("arm64-v8a")
            output.mkdirs()
            project.exec {
                workingDir(rust)
                environment("CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER", ndkBin.resolve("aarch64-linux-android31-clang"))
                environment("CARGO_TARGET_DIR", rust.resolve("target"))
                commandLine("cargo", "build", "--locked", "--target", target)
                if (name == "release") args("--release")
            }
            rust.resolve("target/$target/$name/librelay_engine.so").copyTo(output.resolve("librelay_engine.so"), overwrite = true)
        }
    }
    variant.sources.jniLibs?.addGeneratedSourceDirectory(nativeBuild, RelayNative::libs)
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.material3:material3")
    // Haze 1.1 uses Android RenderEffect for backdrop blur on Compose 1.7 (Apache-2.0).
    implementation("dev.chrisbanes.haze:haze:1.1.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    // Android SDK stubs do not implement org.json in JVM tests. Apache-2.0, test classpath only.
    testImplementation("com.vaadin.external.google:android-json:0.0.20131108.vaadin1")
    // Robolectric (MIT) runs optional Android UI checks on the JVM.
    if (uiChecks) testImplementation("org.robolectric:robolectric:4.14.1")
}

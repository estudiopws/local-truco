import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    alias(libs.plugins.kotlinxSerialization)
}

// iosMain uses the `nwshim` cinterop (see src/nativeInterop/cinterop/nwshim.def), so the shared
// iosMain metadata compilation (IDE, `build`) needs commonized cinterop libraries.
extra["kotlin.mpp.enableCInteropCommonization"] = "true"

kotlin {
    jvm()
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.compilations.getByName("main").cinterops.create("nwshim") {
            definitionFile.set(project.file("src/nativeInterop/cinterop/nwshim.def"))
        }
    }

    androidLibrary {
        namespace = "com.localtruco.transport.lan"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget = JvmTarget.JVM_11 }
    }

    compilerOptions {
        optIn.add("kotlin.concurrent.atomics.ExperimentalAtomicApi")
    }

    sourceSets {
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            api(projects.shared.session)
        }
        commonTest.dependencies {
            implementation(libs.kotlin.test)
            implementation(libs.kotlinx.coroutines.test)
        }
        jvmMain.dependencies {
            // Real mDNS/DNS-SD on the desktop build, so it interoperates with iOS/Android Bonjour.
            implementation("org.jmdns:jmdns:3.6.5")
        }
    }
}

// java.net socket code shared by the JVM and Android targets.
kotlin.sourceSets.named("jvmMain") { kotlin.srcDir("src/socketMain/kotlin") }
kotlin.sourceSets.named("androidMain") { kotlin.srcDir("src/socketMain/kotlin") }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ai.venice.dlsbot"
	ndkVersion = "26.1.10909125"   // đổi thành đúng bản trong SDK\ndk\
    compileSdk = 34

    defaultConfig {
        applicationId = "ai.venice.dlsbot"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
        ndk { abiFilters += listOf("x86_64", "x86", "arm64-v8a") }
        externalNativeBuild {
			cmake {
				arguments += listOf("-DANDROID_STL=c++_static")
				cppFlags += "-O2"
			}
		}
    }

    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }

    buildTypes {
        release { isMinifyEnabled = false }
        debug { isDebuggable = true }
    }

    packaging { jniLibs { useLegacyPackaging = true } }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("org.opencv:opencv:4.10.0")
    implementation("com.google.mlkit:text-recognition:16.0.0")
}
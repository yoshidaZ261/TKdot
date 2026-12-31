plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
}

android {
  namespace = "com.example.tkdot"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.example.tkdot"
    minSdk = 26
    targetSdk = 36
    versionCode = System.getenv("ANDROID_VERSION_CODE")?.toInt()?.also { require(it in 2..2100000000) } ?: 1
    versionName = "0.1.0"
  }

    val releaseKeyPath = System.getenv("ANDROID_KEYSTORE_PATH")
    if (releaseKeyPath != null) {
        signingConfigs {
            create("distribution") {
                storeFile = file(releaseKeyPath)
                storePassword = requireNotNull(System.getenv("ANDROID_KEYSTORE_PASSWORD"))
                keyAlias = requireNotNull(System.getenv("ANDROID_KEY_ALIAS"))
                keyPassword = requireNotNull(System.getenv("ANDROID_KEY_PASSWORD"))
            }
        }
    }
    buildTypes {
        getByName("release") {
            if (releaseKeyPath != null) signingConfig = signingConfigs.getByName("distribution")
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

kotlin {
  jvmToolchain(17)
}

dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.compose.foundation)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.kotlinx.coroutines.android)
  testImplementation(libs.junit)
}

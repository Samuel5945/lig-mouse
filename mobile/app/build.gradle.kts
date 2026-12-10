plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.samuel5945.mwbmobile"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.samuel5945.mwbmobile"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1"
        // 清单地址默认走官网；出包自检时可用 -PupdateUrl=... 临时顶掉
        val updateUrl = (project.findProperty("updateUrl") as String?) ?: "https://ligdesign.win/mouse-update.json"
        buildConfigField("String", "UPDATE_URL", "\"" + updateUrl + "\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
}

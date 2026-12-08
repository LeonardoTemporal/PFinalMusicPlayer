plugins {
    alias(libs.plugins.android.application)
}

fun escapeBuildConfigString(raw: String): String {
    val sb = StringBuilder(raw.length + 4)
    for (ch in raw) {
        when (ch) {
            '\\' -> sb.append("\\\\")
            '"' -> sb.append("\\\"")
            '\n', '\r' -> Unit
            else -> sb.append(ch)
        }
    }
    return "\"$sb\""
}

android {
    namespace = "com.example.pfinalmusicplayer"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.pfinalmusicplayer"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val defaultDjUrl = providers.environmentVariable("VELVET_DJ_DEFAULT_URL").orElse("").get().trim()
        val defaultDjToken = providers.environmentVariable("VELVET_DJ_DEFAULT_TOKEN").orElse("").get().trim()
        buildConfigField("String", "VELVET_DJ_DEFAULT_URL", escapeBuildConfigString(defaultDjUrl))
        buildConfigField("String", "VELVET_DJ_DEFAULT_TOKEN", escapeBuildConfigString(defaultDjToken))
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.dynamicanimation.ktx)
    implementation(libs.androidx.palette.ktx)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.coil)
    implementation(libs.shimmer)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
}
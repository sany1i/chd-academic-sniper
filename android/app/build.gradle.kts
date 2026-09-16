plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.chd.academicsniper"
    // 本机 SDK 只装了 android-34, 因此三者统一为 34
    compileSdk = 34

    defaultConfig {
        applicationId = "com.chd.academicsniper"
        // 24 = Android 7.0, 覆盖约 98% 在用机型, 且避开 multidex/desugaring 的额外配置
        minSdk = 24
        targetSdk = 34
        versionCode = 12
        versionName = "1.1.1"

        // 让 BuildConfig 带上版本信息, 供"关于"页与将来的一致性校验使用
        buildConfigField("String", "APP_VERSION_NAME", "\"1.1.1\"")
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            // 抢票引擎对时序敏感, 关闭代码混淆以免扰动热路径; 用 R8 的资源压缩即可
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 便于自用: 用固定 debug 签名, 免去每次配密钥(不适合上架, 本应用也不上架)
            signingConfig = signingConfigs.getByName("debug")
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    val composeBom = platform("androidx.compose:compose-bom:2024.09.03")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    debugImplementation("androidx.compose.ui:ui-tooling")

    // 网络: 直接用 JDK/Android 自带的 HttpURLConnection + 平台内置 org.json, 零第三方依赖
    // (与桌面版"零 npm 依赖"的取向保持一致, 也省掉一整套版本兼容风险)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    // JVM 单测里 android.jar 的 org.json 是抛异常的桩, 必须换成真实实现才能跑
    testImplementation("org.json:json:20240303")
}
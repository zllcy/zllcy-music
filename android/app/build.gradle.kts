plugins {
    id("com.android.application")
}

val appVersion = Regex("<version>([^<]+)</version>")
    .find(rootProject.file("../pom.xml").readText())
    ?.groupValues
    ?.get(1) ?: "dev"

// 由版本号推导递增的 versionCode（如 2.0.0 -> 20000），保证应用内更新时版本号递增。
val appVersionCode = Regex("(\\d+)\\.(\\d+)(?:\\.(\\d+))?")
    .find(appVersion)
    ?.let { match ->
        val major = match.groupValues[1].toIntOrNull() ?: 0
        val minor = match.groupValues[2].toIntOrNull() ?: 0
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
        maxOf(1, major * 10000 + minor * 100 + patch)
    } ?: 1

android {
    namespace = "com.zllcy.music.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.zllcy.music"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersion
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    lint {
        abortOnError = false
    }

    signingConfigs {
        create("test") {
            // 仓库内的自建测试签名密钥（别名 zllcy），仅用于直接安装测试。
            storeFile = rootProject.file("zllcy-test.jks")
            storePassword = "zllcy123"
            keyAlias = "zllcy"
            keyPassword = "zllcy123"
        }
    }

    buildTypes {
        release {
            // 使用测试签名：无需维护正式发布证书即可直接安装。
            signingConfig = signingConfigs.getByName("test")
            isMinifyEnabled = false
        }
    }
}

dependencies {
    implementation(project(":core"))
    // Android 的 HttpURLConnection 不允许 PROPFIND 等 WebDAV 自定义方法，改由 OkHttp 发送请求。
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // 为 minSdk 26 补齐 List.of / Map.of 等 Java 9+ 集合与 Stream API。
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
}

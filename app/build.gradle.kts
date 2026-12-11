plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Ayarlar: ortam değişkeni > gradle property > varsayılan
fun cfg(name: String, default: String): String =
    System.getenv(name)?.takeIf { it.isNotBlank() }
        ?: (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() }
        ?: default

android {
    namespace = "com.mesflit.reelix"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mesflit.reelix"
        minSdk = 26
        targetSdk = 35
        // Sürüm: tools/bump_version.sh ile değiştirin (version.txt ile birlikte günceller).
        // versionCode = ana*10000 + ara*100 + yama. F-Droid bu iki satırı doğrudan okur.
        versionCode = 20101
        versionName = "2.1.1"
        // Sadece desteklenen dillerin kaynakları pakete girsin
        resourceConfigurations += listOf("en", "tr", "es", "pt-rBR", "fr", "de", "it", "ru", "in")

        buildConfigField("String", "OAUTH_CLIENT_ID", "\"${cfg("OAUTH_CLIENT_ID", "Ov23liXZYeKLBuAxKqcJ")}\"")
        val feedRepo = cfg("REELS_FEED_REPO", "mesflit/reelix-feed")
        buildConfigField("String", "FEED_REPO", "\"$feedRepo\"")
        // Web sürümü ve herkese açık feed.json (GitHub Pages)
        val webUrl = cfg("REELS_WEB_URL", "https://${feedRepo.substringBefore('/')}.github.io/${feedRepo.substringAfter('/')}/")
        buildConfigField("String", "WEB_URL", "\"$webUrl\"")
        // Linklerin uygulamada açılması (App Links) için manifest değerleri
        val webNoScheme = webUrl.substringAfter("://")
        manifestPlaceholders["webHost"] = webNoScheme.substringBefore('/')
        manifestPlaceholders["webPath"] = ("/" + webNoScheme.substringAfter('/', "")).trimEnd('/').ifEmpty { "/" }
        buildConfigField("String", "FEED_CATEGORY", "\"${cfg("REELS_FEED_CATEGORY", "Reels")}\"")
    }

    // version.txt (yayın tetikleyicisi) ile versionName aynı olmalı
    val versionFile = rootProject.file("version.txt").readText().trim()
    require(defaultConfig.versionName == versionFile) {
        "version.txt ($versionFile) ile versionName (${defaultConfig.versionName}) farklı: tools/bump_version.sh kullanın"
    }

    // Release imzası: ortam değişkenlerinden (GitHub secrets) okunur.
    // Anahtar yoksa release imzasız derlenir (F-Droid kendi anahtarıyla imzalar).
    // Yerelde denemek için: ./gradlew assembleRelease -PdebugSignRelease=true
    val keystorePath = cfg("RELEASE_KEYSTORE", "")
    val hasReleaseKey = keystorePath.isNotBlank() && file(keystorePath).exists()
    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = cfg("RELEASE_STORE_PASSWORD", "")
                keyAlias = cfg("RELEASE_KEY_ALIAS", "reelix")
                keyPassword = cfg("RELEASE_KEY_PASSWORD", cfg("RELEASE_STORE_PASSWORD", ""))
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
                ?: if (cfg("debugSignRelease", "false") == "true") signingConfigs.getByName("debug") else null
        }
    }
    // Google'ın şifreli bağımlılık bilgisi APK'ya eklenmesin (F-Droid bunu istemiyor)
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    androidResources {
        // Android 13+ "Uygulama dili" ayarında diller listelensin
        generateLocaleConfig = true
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.1")
    implementation("androidx.media3:media3-database:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    // Play dışından kurulumda Baseline Profile'ı ilk açılışta derler (baseline-prof.txt)
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
}

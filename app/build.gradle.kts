import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Verze z tagu vydání na CI (-PappVersion=0.2); build number z ní (0.2 -> 200, 1.2.3 -> 10203).
// Build bez ní (Android Studio) je „<poslední tag>.99-dev“: nainstaluje se přes vydanou verzi a další vydání zase přes něj.
val lastTag: String? = try {
    providers.exec {
        commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v[0-9]*")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim().removePrefix("v").takeIf { Regex("""\d+(\.\d+)*""").matches(it) }
} catch (e: Exception) {
    null
}
val appVersion: String = (findProperty("appVersion") as String?)?.removePrefix("v")?.takeIf { it.isNotBlank() }
    ?: lastTag?.let { tag -> tag.split('.').let { (it + listOf("0", "0")).take(2) }.joinToString(".") + ".99-dev" }
    ?: "0.1"
val appVersionCode: Int = appVersion.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    .let { (it.getOrElse(0) { 0 } * 10_000) + (it.getOrElse(1) { 0 } * 100) + it.getOrElse(2) { 0 } }.coerceAtLeast(1)

android {
    // testovací vektory šifrování (docs/crypto-vectors-v1.json) pro instrumentované testy
    sourceSets.getByName("androidTest").assets.srcDir("$rootDir/docs")
    namespace = "cz.natsu.accountant"
    compileSdk = 37

    defaultConfig {
        applicationId = "cz.natsu.accountant"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 37
        versionCode = appVersionCode
        versionName = appVersion
    }

    // Podpis release klíčem (stejně jako Automation): na CI z prostředí (SIGNING_*), na počítači
    // z local.properties (není v gitu): signing.storeFile, signing.storePassword, signing.keyAlias, signing.keyPassword.
    // Se stejným klíčem jdou buildy z Android Studia instalovat přes vydanou verzi a naopak. Bez klíče podepisuje debug klíč.
    val localProperties = Properties().apply {
        rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    }
    val env = System.getenv("SIGNING_STORE_FILE")?.takeIf { it.isNotBlank() }
    fun signingValue(envKey: String, localKey: String) =
        (if (env != null) System.getenv(envKey) else localProperties.getProperty(localKey))?.takeIf { it.isNotEmpty() }
    val store = env ?: localProperties.getProperty("signing.storeFile")?.takeIf { it.isNotBlank() }
    val storePass = signingValue("SIGNING_STORE_PASSWORD", "signing.storePassword")
    val alias = signingValue("SIGNING_KEY_ALIAS", "signing.keyAlias")
    val keyPass = signingValue("SIGNING_KEY_PASSWORD", "signing.keyPassword") ?: storePass
    val hasSigning = store != null && file(store).exists() && storePass != null && alias != null && keyPass != null
    signingConfigs {
        if (hasSigning) create("release") {
            storeFile = file(store!!)
            storePassword = storePass
            keyAlias = alias
            keyPassword = keyPass
        }
    }

    buildTypes {
        debug {
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasSigning) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.navigation:navigation-compose:2.10.2")

    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.work:work-runtime-ktx:2.10.1")
    // Zámek aplikace (otisk / zámek telefonu) a widget na plochu
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")
    implementation("sh.calvin.reorderable:reorderable:2.4.3")
    // Rozpoznání textu účtenek přímo v telefonu (model je součástí aplikace, bez internetu)
    implementation("com.google.mlkit:text-recognition:16.0.1")
    // QR platby (model je součástí aplikace)
    implementation("com.google.mlkit:barcode-scanning:17.3.0")
    // Text z PDF výpisů z banky
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")

    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    // Šifrování pro synchronizaci (docs/crypto-format.md) – libsodium
    implementation("com.ionspin.kotlin:multiplatform-crypto-libsodium-bindings:0.9.6")
    implementation("net.java.dev.jna:jna:5.18.1@aar") // přímé volání crypto_pwhash (viz CryptoV1)
    // QR kód klíče pro obnovení (jen vytvoření obrázku, bez kamery)
    implementation("com.google.zxing:core:3.5.3")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

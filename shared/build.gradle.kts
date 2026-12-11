// Sdílená logika pro aplikaci a web (Compose Wasm): šifrovací formát, formát záznamů, slučování, schéma sync.
plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    android {
        namespace = "cz.natsu.accountant.shared"
        compileSdk = 37
        minSdk = 26
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        androidMain.dependencies {
            // libsodium (stejné jako dřív v aplikaci)
            implementation("com.ionspin.kotlin:multiplatform-crypto-libsodium-bindings:0.9.6")
            implementation("net.java.dev.jna:jna:5.18.1@aar")
        }
        wasmJsMain.dependencies {
            implementation(npm("libsodium-wrappers-sumo", "0.7.15"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
        }
    }
}

// Testovací vektory z docs/ jako Kotlin konstanta (na webu se soubory číst nedají)
val genVectors by tasks.registering {
    val src = rootProject.file("docs/crypto-vectors-v1.json")
    val out = layout.buildDirectory.dir("generated/vectors")
    inputs.file(src)
    outputs.dir(out)
    doLast {
        val f = out.get().file("cz/natsu/accountant/sync/crypto/VectorsData.kt").asFile
        f.parentFile.mkdirs()
        val q = "\"\"\""
        val dollar = "\${'$'}"
        f.writeText("package cz.natsu.accountant.sync.crypto\n\ninternal const val VECTORS_JSON = " + q +
            src.readText().replace("$", dollar) + q + "\n")
    }
}
kotlin.sourceSets.commonTest { kotlin.srcDir(genVectors) }

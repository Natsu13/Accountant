// Sdílená logika pro aplikaci a web: šifrování, slučování, schéma sync, kalkulačka, peníze, data.
// Web v TypeScriptu (webapp/) používá JS knihovnu z cíle js (build/dist/js/productionLibrary).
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
        // commonTest i na JVM (logika aplikace)
        withHostTestBuilder {}
    }
    @OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)
    wasmJs {
        nodejs()
        browser()
    }
    js {
        outputModuleName = "accountant-shared"
        browser { testTask { enabled = false } }
        nodejs()
        useEsModules()
        binaries.library()
        generateTypeScriptDefinitions()
    }

    sourceSets {
        commonMain.dependencies {
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
            // jen anotace entit (Room 2.8 má i cíle js a wasmJs); databáze sama zůstává v aplikaci
            implementation("androidx.room:room-common:2.8.5")
        }
        androidMain.dependencies {
            // libsodium (stejné jako dřív v aplikaci)
            implementation("com.ionspin.kotlin:multiplatform-crypto-libsodium-bindings:0.9.6")
            implementation("net.java.dev.jna:jna:5.18.1@aar")
        }
        webMain.dependencies {
            // BigInteger pro webovou obdobu BigDecimal
            implementation("com.ionspin.kotlin:bignum:0.3.10")
        }
        wasmJsMain.dependencies {
            implementation(npm("libsodium-wrappers-sumo", "0.7.15"))
        }
        jsMain.dependencies {
            implementation(npm("libsodium-wrappers-sumo", "0.7.15"))
        }
        getByName("androidHostTest").dependencies {
            implementation(kotlin("test-junit"))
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
    val calc = rootProject.file("docs/calc-vectors.json")
    val out = layout.buildDirectory.dir("generated/vectors")
    inputs.files(src, calc)
    outputs.dir(out)
    doLast {
        val f = out.get().file("cz/natsu/accountant/sync/crypto/VectorsData.kt").asFile
        f.parentFile.mkdirs()
        val q = "\"\"\""
        val dollar = "\${'$'}"
        f.writeText("package cz.natsu.accountant.sync.crypto\n\ninternal const val VECTORS_JSON = " + q +
            src.readText().replace("$", dollar) + q + "\n")
        val c = out.get().file("cz/natsu/accountant/calc/CalcVectorsData.kt").asFile
        c.parentFile.mkdirs()
        c.writeText("package cz.natsu.accountant.calc\n\ninternal const val CALC_VECTORS_JSON = " + q +
            calc.readText().replace("$", dollar) + q + "\n")
    }
}
kotlin.sourceSets.commonTest { kotlin.srcDir(genVectors) }

// Šifrování potřebuje nativní libsodium pro Android; na JVM hostiteli ho ověřují testy v emulátoru (app androidTest).
tasks.withType<Test>().configureEach {
    filter { excludeTestsMatching("cz.natsu.accountant.sync.crypto.*") }
}

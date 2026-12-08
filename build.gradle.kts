plugins {
    id("com.android.application") version "9.5.2" apply false
    // AGP 9 má Kotlin vestavěný – bez samostatného pluginu org.jetbrains.kotlin.android.
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.14" apply false
}

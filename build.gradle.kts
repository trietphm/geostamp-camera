plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 has Kotlin built in. Declaring KGP here only pins its version to match the Compose compiler.
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}

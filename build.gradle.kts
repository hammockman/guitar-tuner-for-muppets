// Root build file: declares plugin versions once, so every module agrees.
// "apply false" = make available, but don't apply to the root project itself.
plugins {
    id("com.android.application") version "8.13.0" apply false
    id("org.jetbrains.kotlin.android") version "2.1.21" apply false
}

# Device tests reach into the app, Compose, and Kotlin from a separate APK, so those stay
# whole. R8 still processes SQLCipher and BouncyCastle, which is what these runs check.
-keep class dev.dotsuite.ghostboard.** { *; }
-keep class androidx.** { *; }
-keep class kotlin.** { *; }
-keep class kotlinx.** { *; }
-dontwarn **

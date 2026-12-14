# Add project specific ProGuard rules here.

# Compose / AndroidX / Coil / DataStore ship their own consumer rules.

# Keep DataStore preference keys and serializers used via reflection-free APIs (safety net).
-keep class androidx.datastore.** { *; }
-dontwarn androidx.datastore.**

# Coil loads decoders/plugins dynamically.
-keep class coil.** { *; }
-dontwarn coil.**

# ExifInterface uses annotations only; silence any optional dependency warnings.
-dontwarn androidx.exifinterface.**

# Keep line numbers for readable crash reports from Play vitals.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

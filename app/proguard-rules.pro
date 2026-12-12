# Keep rules for Masaken Mesaimeer release minification (R8)

-keepattributes SourceFile,LineNumberTable
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep <fields>;
    @androidx.annotation.Keep <methods>;
}

# Room entities and database classes
-keep class com.example.data.db.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.**

# Firestore DTOs and WorkManager workers
-keep class com.example.data.cloud.FirestoreUserProfile { *; }
-keep class com.example.data.cloud.FirestoreSyncWorker { *; }
-keep class com.example.data.sync.DailyBackupWorker { *; }

# SQLCipher and Biometric
-keep class net.zetetic.database.sqlcipher.** { *; }
-dontwarn net.zetetic.**
-dontwarn org.robolectric.**

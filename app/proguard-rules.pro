# Preserve stack trace metadata for readable local crash logs
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# Application entry point
-keep class dev.jj.player.JJApp { *; }

# libVLC JNI classes and native callbacks
-keep class org.videolan.libvlc.** { *; }
-keepclassmembers class org.videolan.libvlc.** { *; }
-dontwarn org.videolan.libvlc.**

# Kotlinx Serialization (AppSettings, enums, generated serializers)
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class dev.jj.player.data.AppSettings { *; }
-keep class dev.jj.player.data.AppSettings$Companion { *; }
-keep class dev.jj.player.data.AppSettings$$serializer { *; }
-keep class dev.jj.player.data.ResumeMode { *; }
-keep class dev.jj.player.data.EndBehavior { *; }
-keepclasseswithmembers class dev.jj.player.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room database, DAO, and entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class dev.jj.player.data.AppDatabase { *; }
-keep class dev.jj.player.data.AppDatabase_Impl { *; }
-keep class dev.jj.player.data.MediaStateDao { *; }
-keep class dev.jj.player.data.MediaStateDao_Impl { *; }
-keep class dev.jj.player.data.MediaStateEntity { *; }
-dontwarn androidx.room.paging.**

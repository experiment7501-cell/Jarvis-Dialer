# Preserve AIDL binder interfaces across R8/ProGuard optimization
-keep class com.rupam.jarvis.bridge.** { *; }
-keep interface com.rupam.jarvis.bridge.** { *; }
-keepclassmembers class * implements com.rupam.jarvis.bridge.IJarvisPhoneBridge { *; }
-keepclassmembers class * implements com.rupam.jarvis.bridge.IJarvisBridgeCallback { *; }

# Preserve Room entities, DAOs, and generated database classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep class com.rupam.jarvis.phone.data.** { *; }

# Preserve Telecom Services, BroadcastReceivers, ContentProviders & FileProvider
-keep class com.rupam.jarvis.phone.JarvisInCallService { *; }
-keep class com.rupam.jarvis.phone.JarvisCallScreeningService { *; }
-keep class com.rupam.jarvis.phone.JarvisBridgeService { *; }
-keep class com.rupam.jarvis.phone.JarvisBridgeBroadcastReceiver { *; }
-keep class com.rupam.jarvis.phone.CallNotificationActionReceiver { *; }
-keep class com.rupam.jarvis.phone.RecordingsContentProvider { *; }
-keep class androidx.core.content.FileProvider { *; }

# Preserve Kotlin metadata and Coroutine runtime classes
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }
-keepclassmembers class kotlinx.coroutines.** { *; }

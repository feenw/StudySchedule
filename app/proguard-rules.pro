# ---- kotlinx.serialization ----
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.studyschedule.app.**$$serializer { *; }
-keepclassmembers class com.studyschedule.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.studyschedule.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ---- OkHttp / Jsoup ----
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**

# ---- WorkManager ----
# Worker 由 WorkManager 用 Class.forName + 反射构造，类名和构造函数一旦被混淆就会在
# 运行时报 ClassNotFoundException / NoSuchMethodException。这里保留全部 Worker。
-keep class com.studyschedule.app.work.** { *; }
-keepnames class * extends androidx.work.ListenableWorker
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ---- 系统绑定的组件 ----
# 通知监听服务由 system_server 绑定，类名必须保留
-keep class com.studyschedule.app.notify.QqNotificationListener { *; }

# ---- Room ----
# Room 生成的 *_Impl 由 RoomDatabase 反射加载
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.paging.**

# ---- ML Kit 中文文字识别 ----
# OCR 依赖 native 库与内部反射注册的 provider，保守放行，避免识别直接失效
-dontwarn com.google.mlkit.**
-keep class com.google.mlkit.vision.text.** { *; }
-keep class com.google.mlkit.vision.text.chinese.** { *; }
-keep class com.google.mlkit.common.sdkinternal.** { *; }

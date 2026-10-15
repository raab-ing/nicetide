# kotlinx.serialization — generated serializers are looked up reflectively
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.nicetide.tides.** {
    *** Companion;
}
-keepclasseswithmembers class com.nicetide.tides.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nicetide.tides.**$$serializer { *; }

# Glance widgets are instantiated by the framework via reflection
-keep public class * extends androidx.glance.appwidget.GlanceAppWidget
-keep public class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
-keep public class * extends androidx.glance.GlanceAppWidget

# WorkManager workers are constructed by name
-keep public class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

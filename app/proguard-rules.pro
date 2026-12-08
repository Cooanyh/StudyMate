-keep class xin.coren.studymate.data.model.** { *; }
-keep class xin.coren.studymate.data.ai.** { *; }
-keep class xin.coren.studymate.ui.feature.** { *; }
-keep class xin.coren.studymate.widget.** { *; }
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <methods>;
    @androidx.annotation.Keep <fields>;
}
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep @kotlinx.serialization.Serializable class * { *; }
-keepclassmembers class * implements kotlinx.serialization.KSerializer {
    public static ** INSTANCE;
}
-dontwarn com.alibaba.fastjson2.**
-keep class com.alibaba.fastjson2.** { *; }

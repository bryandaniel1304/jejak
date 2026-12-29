# Keep kotlinx.serialization generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.jejak.data.**$$serializer { *; }
-keepclassmembers class app.jejak.data.** {
    *** Companion;
}
-keepclasseswithmembers class app.jejak.data.** {
    kotlinx.serialization.KSerializer serializer(...);
}

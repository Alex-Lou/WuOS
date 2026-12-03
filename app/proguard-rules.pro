# kotlinx.serialization: keep the generated serializers of our @Serializable classes.
-keepattributes *Annotation*, InnerClasses
-keepclassmembers class app.wuos.** {
    *** Companion;
}
-keepclasseswithmembers class app.wuos.** {
    kotlinx.serialization.KSerializer serializer(...);
}

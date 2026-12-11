# kotlinx.serialization: le classi @Serializable restano con i loro serializzatori
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class org.horizon.workspace.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class org.horizon.workspace.**$$serializer { *; }

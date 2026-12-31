# Minimal keep rules for the minified release build.

# Keep serialization contracts/models used through generated serializers and reflective lookups.
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*, Exceptions
-keep class com.vabotham.core.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.vabotham.core.**$$serializer { *; }
-keepclassmembers class com.vabotham.core.** {
    *** Companion;
}
-keepclasseswithmembers class com.vabotham.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep app-module @Serializable contracts (widget snapshot persistence).
-keep,includedescriptorclasses class com.vabotham.app.**$$serializer { *; }
-keepclassmembers class com.vabotham.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.vabotham.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep shared-module @Serializable contracts (focus timer + diagnostics persistence).
-keep,includedescriptorclasses class com.vabotham.shared.**$$serializer { *; }
-keepclassmembers class com.vabotham.shared.** {
    *** Companion;
}
-keepclasseswithmembers class com.vabotham.shared.** {
    kotlinx.serialization.KSerializer serializer(...);
}

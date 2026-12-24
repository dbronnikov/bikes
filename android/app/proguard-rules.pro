# BayRide ProGuard / R8 rules
-keepattributes *Annotation*
-keep class kotlinx.serialization.** { *; }
-keep class com.bayride.app.model.** { *; }

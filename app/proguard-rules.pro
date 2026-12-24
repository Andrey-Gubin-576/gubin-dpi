# Keep JNI methods
-keepclasseswithmembernames class * {
    native <methods>;
}

-keep class app.gubindpi.core.ByeDpiProxy { *; }
-keep class app.gubindpi.core.DnsBridge { *; }

-keep,allowoptimization class app.gubindpi.core.TProxyService { *; }
-keep,allowoptimization class app.gubindpi.activities.** { *; }
-keep,allowoptimization class app.gubindpi.services.** { *; }
-keep,allowoptimization class app.gubindpi.receiver.** { *; }

-keep class app.gubindpi.fragments.** {
    <init>();
}

-keep,allowoptimization class app.gubindpi.data.** {
    <fields>;
}

-keepattributes Signature
-keepattributes *Annotation*

-repackageclasses 'ru.romanvht'
-renamesourcefileattribute ''
-keepattributes SourceFile,InnerClasses,EnclosingMethod,Signature,RuntimeVisibleAnnotations,*Annotation*,*Parcelable*
-allowaccessmodification
-overloadaggressively
-optimizationpasses 5
-verbose
-dontusemixedcaseclassnames
-adaptclassstrings
-adaptresourcefilecontents **.xml,**.json
-adaptresourcefilenames **.xml,**.json
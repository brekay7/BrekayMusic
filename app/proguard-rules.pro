# Preserve names in stored preferences, saved Compose state, and the extractor's JS bindings.
-keep enum id.brekay.music.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-keep class * extends com.google.protobuf.GeneratedMessageLite { *; }
-keep class org.schabi.newpipe.extractor.services.youtube.** { *; }
-keep class id.brekay.music.MusicModel { public <init>(...); }
# Android uses the interpreter. Java desktop bean reflection and JVM invokedynamic are not used.
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn jdk.dynalink.**

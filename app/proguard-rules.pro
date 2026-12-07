-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ONNX Runtime uses JNI and reflection.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# JavaMail (Gmail IMAP/SMTP)
-keep class com.sun.mail.** { *; }
-keep class javax.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-keep class myjava.awt.datatransfer.** { *; }
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.security.**
-dontwarn com.sun.mail.**
-dontwarn javax.activation.**
-dontwarn myjava.awt.datatransfer.**


# Room (used by WorkManager) creates its databases by reflection with the no-argument constructor.
# The stricter R8 in AGP 9 removed it, so the app crashed on start: keep it.
-keep class * extends androidx.room.RoomDatabase { <init>(); }

# Modules run JavaScript on Rhino, which finds its own classes by reflection. Keep it whole and quiet its
# optional references to Java desktop APIs that Android doesn't have.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn org.mozilla.classfile.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# TDLib (Telegram): JNI creates and reads these classes by name.
-keep class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**

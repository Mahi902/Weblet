# WorkManager instantiates RefreshWorker reflectively; keep its constructor.
-keep class com.mahi902.weblet.RefreshWorker { <init>(...); }

# Rhino (widget scripting) – optional JDK classes that do not exist on Android.
-keep class org.mozilla.javascript.** { *; }
-dontwarn org.mozilla.javascript.**
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn javax.lang.model.**

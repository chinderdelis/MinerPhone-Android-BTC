# JNI entry points are resolved by symbol name
# (Java_com_minerphone_original_nativebridge_Native_*), so the class and
# its native methods must not be renamed or removed.
-keep class com.minerphone.original.nativebridge.Native { *; }

# The Paho MQTT client instantiates network modules reflectively and
# loads localized message bundles by resource name.
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.**

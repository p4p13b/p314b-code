# Sin reflexión propia: alcanza con las reglas por defecto.

# Dictado propio: Vosk usa JNA (reflexión sobre las clases nativas).
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

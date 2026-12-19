# WebRTC
-keep class org.webrtc.** { *; }
# Gson models
-keep class com.shishir.staylinked.data.model.** { *; }
# Firebase / Play services
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-dontwarn org.webrtc.**
# Credential Manager
-keep class androidx.credentials.** { *; }
# Rules for release builds. Libraries used here (Koin, kotlinx.serialization, Compose) ship their own consumer rules.

# The QR code scanner creates its parts by name. Its own rule keeps those classes without their constructors, which
# R8 no longer adds by itself: opening the scanner crashed.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

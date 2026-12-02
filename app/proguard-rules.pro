# PDFBox-Android & optional crypto/awt classes
-keep class com.tom_roush.pdfbox.** { *; }
-dontwarn com.tom_roush.pdfbox.**
-dontwarn com.tom_roush.fontbox.**
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
-dontwarn javax.xml.**
-dontwarn org.apache.**

# Room DB & Models
-keep class com.docuscan.pro.data.db.** { *; }
-keep class com.docuscan.pro.data.prefs.** { *; }
-keep class com.docuscan.pro.engine.ScanFilter { *; }

# ML Kit & CameraX
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.camera.**

# Apache POI & XMLBeans
-dontwarn org.apache.poi.**
-dontwarn org.apache.xmlbeans.**
-dontwarn org.openxmlformats.schemas.**
-dontwarn org.etsi.**
-dontwarn org.w3.**
-dontwarn com.microsoft.schemas.**
-dontwarn com.graphbuilder.**
-dontwarn org.apache.logging.log4j.**
-dontwarn com.fasterxml.aalto.**

-keep class schemaorg_apache_xmlbeans.** { *; }
-keep class org.apache.xmlbeans.** { *; }
-keep class org.apache.poi.** { *; }
-keepclassmembers class * extends org.apache.xmlbeans.XmlObject { *; }
-keep class com.fasterxml.aalto.stax.** { *; }

# OpenPDF & Android AWT
-dontwarn org.bouncycastle.**
-dontwarn java.awt.**
-dontwarn java.lang.invoke.**
-keep class com.lowagie.** { *; }
-keep class org.apache.harmony.awt.** { *; }

# PDFBox-Android
-dontwarn com.tom_roush.pdfbox.**
-keep class com.tom_roush.pdfbox.** { *; }

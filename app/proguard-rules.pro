# The downloader engine reads JSON into these classes by reflection and unpacks its zips.
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-keep class org.apache.commons.compress.** { *; }
# Watch room server
-keep class fi.iki.elonen.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-dontwarn **

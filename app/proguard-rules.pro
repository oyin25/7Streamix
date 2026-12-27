-repackageclasses
-ignorewarnings
-dontwarn
-dontnote

# smaller memory footprint, shrink only
-dontobfuscate
-dontoptimize

-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*,InnerClasses,EnclosingMethod

# YouTube embed bridge
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Media3 loads these by reflection (HLS/DASH/FFmpeg), so keep only them
-keepclassmembers class androidx.media3.exoplayer.hls.HlsMediaSource$Factory { <init>(...); }
-keepclassmembers class androidx.media3.exoplayer.dash.DashMediaSource$Factory { <init>(...); }
-keepclassmembers class androidx.media3.exoplayer.smoothstreaming.SsMediaSource$Factory { <init>(...); }
-keep class androidx.media3.decoder.ffmpeg.** { *; }

-keepclasseswithmembernames class * { native <methods>; }
-keep class * extends android.app.Activity
-keep class * extends androidx.fragment.app.Fragment
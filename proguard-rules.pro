# Keep LumaTV manifest entry points
-keep public class com.igor.firelauncher.MainActivity { *; }
-keep public class com.igor.firelauncher.TvActivity { *; }
-keep public class com.igor.firelauncher.BootReceiver { *; }
-keep public class com.igor.firelauncher.HomeInterceptorService { *; }

# Keep ExoPlayer reflection factories used by DefaultMediaSourceFactory
-keepclasseswithmembers class com.google.android.exoplayer2.source.dash.DashMediaSource$Factory {
    <init>(com.google.android.exoplayer2.upstream.DataSource$Factory);
}
-keepclasseswithmembers class com.google.android.exoplayer2.source.hls.HlsMediaSource$Factory {
    <init>(com.google.android.exoplayer2.upstream.DataSource$Factory);
}
-keepclassmembers class com.google.android.exoplayer2.upstream.RawResourceDataSource {
    public static android.net.Uri buildRawResourceUri(int);
}
-keepclassmembernames class com.google.common.base.Function { *; }

# Optional ExoPlayer extensions not bundled
-dontwarn com.google.android.exoplayer2.ext.**
-dontwarn com.google.android.exoplayer2.source.smoothstreaming.**
-dontwarn com.google.android.exoplayer2.source.rtsp.**
-dontwarn com.google.android.exoplayer2.source.dash.offline.**
-dontwarn com.google.android.exoplayer2.source.hls.offline.**

# Guava & annotation compile-only references
-dontwarn org.checkerframework.**
-dontwarn kotlin.**
-dontwarn javax.annotation.**
-dontwarn java.lang.ClassValue
-dontwarn java.lang.SafeVarargs
-dontwarn javax.lang.model.element.Modifier
-dontwarn sun.misc.Unsafe
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn androidx.annotation.**

-allowaccessmodification
-repackageclasses 'o'

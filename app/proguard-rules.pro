# The source is public; readable stack traces are worth more than short names.
-dontobfuscate

# native/mpv_jni.c looks these up by name.
-keep class app.meridian.client.mpv.MpvLib { native <methods>; }
-keep interface app.meridian.client.mpv.MpvSource { *; }
-keep interface app.meridian.client.mpv.MpvStream { *; }

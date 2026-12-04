# Keep source file & line numbers for clear crash stack traces in production
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve Camera2 / ExifInterface reflection contracts if needed
-keepclassmembers class * extends android.hardware.camera2.CameraCaptureSession$StateCallback { *; }
-keepclassmembers class * extends android.hardware.camera2.CameraDevice$StateCallback { *; }

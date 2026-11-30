# Keep the WorkManager worker: it is instantiated reflectively by the framework.
-keep class dev.grubfx.pbs.android.client.engine.BackupForegroundWorker { *; }
-keep class dev.grubfx.pbs.android.client.engine.BackupForegroundWorker$Companion { *; }

# The native CLI binary is looked up by name inside nativeLibraryDir, keep the field name.
-keepclassmembers class dev.grubfx.pbs.android.client.engine.PbsProcessRunner {
    <fields>;
}

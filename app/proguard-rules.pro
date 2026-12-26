-dontwarn io.github.libxposed.annotation.**
-adaptresourcefilecontents META-INF/xposed/java_init.list

# Keep Xposed module entry class name & no-arg constructor for LSPosed reflection loading.
-keep,allowoptimization public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}

# Keep libxposed service ContentProvider & AIDL Parcelables.
-keep public class io.github.libxposed.service.XposedProvider {
    public <init>();
}
-keep class io.github.libxposed.service.HookedProcess {
    public static final android.os.Parcelable$Creator CREATOR;
}

# Keep DexKit JNI bridge & query schema classes for lazy fallback symbol scanning.
-keep class org.luckypray.dexkit.** { *; }
-dontwarn org.luckypray.dexkit.**

-allowaccessmodification
-repackageclasses

# AndroidLibClashLite supplies its gomobile JNI keep rules in the AAR.

# Optional platform notification entry points resolved reflectively by MihomoPlatformNotifications.
-keepclassmembers class libclash.Libclash {
    public static void notifyDnsChanged(java.lang.String);
    public static void notifyInstalledAppsChanged(java.lang.String);
}

# Native JNI bridge registered by libhev-socks5-tunnel.so.
-keep class engine.vpn.hevtun.HevTunNative {
    native <methods>;
}

# Navigation3 saves and restores NavKey routes via kotlinx.serialization.
-keep,allowoptimization class app.navigation.Route$* {
    *** serializer();
}

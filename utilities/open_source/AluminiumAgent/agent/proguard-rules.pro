# Entry points invoked by app_process.
-keep class com.microsoft.hobl.agent.Server {
    public static void main(java.lang.String[]);
}
-keep class com.microsoft.hobl.agent.ScreenServer {
    public static void main(java.lang.String[]);
}
-keep class com.microsoft.hobl.agent.WallpaperTool {
    public static void main(java.lang.String[]);
}
-keep class com.microsoft.hobl.agent.WakeTool {
    public static void main(java.lang.String[]);
}
# The alarm service calls WakeTool's listener through Binder.onTransact.
-keep class com.microsoft.hobl.agent.WakeTool$Listener {
    protected boolean onTransact(int, android.os.Parcel, android.os.Parcel, int);
}

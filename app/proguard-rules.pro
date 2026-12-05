# Java Proxy uses declared checked exceptions to decide whether a handler's
# failure can pass through. Without this, an expected stream-open failure gets
# wrapped in UndeclaredThrowableException and bypasses the preview retry path.
-keepattributes Exceptions

# AdbSocketClient implements dadb through Java Proxy. Its invocation handlers
# dispatch by method name and reflectively call the Kotlin DefaultImpls bridges.
# Keep these API surfaces together; broad package rules would retain unused code.
-keep interface dadb.Dadb {
    *;
}
-keep class dadb.Dadb$DefaultImpls {
    public static <methods>;
}

# The socket-timeout proxy also uses these exact names for video/health reads.
-keep interface app.tela.core.adb.AdbSocketClient$IdleReadable {
    *;
}

# 协议层是纯 Kotlin，无反射。
# Shizuku UserService 由 Shizuku 按类名反射创建，类名和 AIDL 接口都要保留
-keep class dev.xiaomipb.app.privileged.ShellService { *; }
-keep class dev.xiaomipb.app.privileged.IShellService { *; }
-keep class dev.xiaomipb.app.privileged.IShellService$* { *; }

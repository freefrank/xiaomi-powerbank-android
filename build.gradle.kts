plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// 源码在 ownCloud 同步目录里，本地构建输出放到同步目录之外，避免同步客户端锁文件或上传中间产物。
// 设置 XPB_BUILD_DIR 可覆盖；CI 使用默认 build/ 目录。
val outRoot = System.getenv("XPB_BUILD_DIR")
    ?: System.getenv("LOCALAPPDATA")?.let { "$it/xiaomi-powerbank-android-build" }
if (outRoot != null && System.getenv("CI") == null) {
    allprojects {
        layout.buildDirectory.set(file("$outRoot/${project.name}"))
    }
}

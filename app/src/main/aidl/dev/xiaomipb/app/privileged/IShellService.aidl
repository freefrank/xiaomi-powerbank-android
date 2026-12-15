package dev.xiaomipb.app.privileged;

// 在 Shizuku 启动的 shell 身份进程里执行命令
interface IShellService {
    // 返回 "<退出码>\n<输出>"
    String exec(String command) = 1;

    // Shizuku 约定的销毁方法
    void destroy() = 16777114;
}

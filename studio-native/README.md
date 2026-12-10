# Lemon Studio

Windows x64 原生 C++17 应用。Qt Widgets 管理编辑器与面板，QGraphicsView 使用 QOpenGLWidget 视口。图形设备不支持 OpenGL 时可以运行 LemonStudio.exe --raster。

## 构建与运行

在仓库根目录用 PowerShell 7 执行以下命令。

```powershell
pwsh -File .\studio-native\build.ps1
.\target\LemonStudio\LemonStudio.exe
```

脚本参数 -Qt、-Tools、-Jdk 分别指向 Qt 6.10 mingw_64、含 mingw1310_64 与 Ninja 的 Qt Tools 和 JDK 21。需要 CMake。复制发行版时保留整个 target\LemonStudio 文件夹。target 会被 Maven clean 移除。

程序启动时编译 Orbit.lemon。打开可选择 examples 中的文件。F5 重新编译，Ctrl+S 另存为。单击节点定位源码，双击含子节点的节点深入，滚轮缩放，拖动画布平移。执行回放中拖动滑块查看各帧的变量、堆和输出。

## 数据和验证

Bridge 以独立进程调用本仓库 StudioEngine，使用 UTF-8 文件传递请求和结果。每次运行最多记录 2000 步。关闭应用时释放临时目录。无需 HTTP 端口。原 Web Studio 保留。

LemonStudio.exe --test 运行内置示例，遍历六页，写入 test-0.png 至 test-5.png，并检查最终输出和 OpenGL 帧。--test --raster 测试软件路径。测试要求程序目录可写。退出码 0 表示通过，3 表示断言失败，5 表示超时。


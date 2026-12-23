# sleepDoctor

**0.5.0-gray.1 · Android 本地灰测**。夜间报告新增整机电量曲线和电池温度，可在“设置”关闭记录。电量变化还包括系统和其他应用的消耗。点击“开始监测”，按需勾选“仅本次保存命中的声音片段”。停止后可在报告里回听与删除片段。通过日历查历史、补记睡眠，通过趋势查看近 7 天或 30 天的变化。模型选择和手动更新已移至“设置”。

[安装包](dist/gray/sleepDoctor-0.5.0-gray.1.apk) · [本机下载页](http://127.0.0.1:18435/) · [版本与复测指南](docs/gray.md) · [更新记录](docs/releases/README.md) · [睡眠日历与片段](docs/sleep-journal.md) · [电量记录与实测方法](docs/energy.md) · [本版验收结果](docs/power-results.md)

监测历史、电量记录、打卡和可选的音频片段存入本机 SQLite。每 30 秒保存统计进度，意外停止后可能丢失未完成的片段。默认不保存音频。声音分类在本机执行，只有点击检查或下载更新时才会请求回环服务。记录时长不等于睡眠时长。人声不能确定为梦话，未实现手表同步或睡眠分期。

- [版本计划](docs/roadmap.md) 已将自动识别睡眠周期、清醒、入睡、浅睡和深睡列入 [v0.8 目标](docs/v0.8-sleep.md)。[走势图交互预览](docs/prototypes/sleep-stages.html)仅使用示例数据，可下载后在本机浏览器打开。
- [调研与选型](docs/research.md) 包含参考项目、平台权限、算法、功耗和 APK 分发风险。
- [鼾声与睡眠说话录音 A/B 实验](docs/audio-ab.md) 包含 Sleep Secret 复用范围、单元测试、模拟器回放、逐条结果和复跑命令。CED 实验包与灰测包可并存。
- [0.1.0 验证记录与设备测试计划](docs/verification.md) 保留早期测试基线。
- [项目约定](AGENTS.md) 由项目所有者维护。当前使用已确认的深夜静谧风格。

## 本机开发

在仓库根目录打开 PowerShell。复用已有 JDK 21，Java 编译目标为 17。环境脚本只影响当前 PowerShell 进程。Gradle、Android 用户目录、模拟器和临时文件均放在 D 盘。首次解析依赖需要网络。

```powershell
. .\scripts\env.ps1
.\gradlew.bat -PcoreOnly :core:test
```

核心模块位于 [core](core/src/main/java/dev/sleepdoctor/core/SoundMeter.java)。输入单声道 PCM16，输出非全零秒数、全零秒数、中断次数与最大一秒 RMS dBFS。采集端确认中断时调用一次 `markInterruption()`，丢弃未满一秒的片段，保留已完成的统计。全零输入不会自动认定为中断。无真实采集、文件写入或模型调用。测试报告在 `core/build/reports/tests/test/index.html`。

## Android 环境

采用 [AGP 9.1.1](https://developer.android.com/build/releases/agp-9-1-0-release-notes)、Gradle 9.3.1、compile/target SDK 36、min SDK 26。灰测包名为 `dev.sleepdoctor.app.gray`，调试实验包为 `dev.sleepdoctor.app.lab`。本机的 `D:\Program Files` 目录受保护，实际 SDK 位于 `D:\ProgramFiles\Android\Sdk`。其他设备可设置 `SLEEPDOCTOR_SDK` 并确保 local.properties 的 sdk.dir 一致。

可先用 `.\scripts\setup-android.ps1 -WithEmulator -WhatIf` 预演。首次安装前请阅读 [Google Android SDK 许可协议](https://developer.android.com/studio/terms)。安装脚本使用 Android CLI，去掉 `-WithEmulator` 可仅安装构建和真机工具。本机已安装，可跳过 setup-android。

```powershell
. .\scripts\env.ps1
.\scripts\setup-android.ps1 -WithEmulator
.\gradlew.bat :core:test :app:lintDebug :app:assembleDebug
```

构建成功后，调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。本机默认 ADB 端口 5037 无法连接，项目环境脚本使用 5041。以下命令在独立端口启动无窗口、无主机音频的模拟器。已有模拟器运行时跳过启动步骤。

```powershell
emulator.exe -accel-check
emulator.exe -list-avds
Start-Process -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList '-avd sleepDoctor_API_34 -port 5582 -no-window -no-snapshot -gpu host -feature -Vulkan -no-audio' -WindowStyle Hidden
# 等待启动后连接。使用交互界面时可以直接运行 emulator.exe -avd sleepDoctor_API_34 -port 5582
adb.exe connect 127.0.0.1:5583
adb.exe devices -l
```

若加速不可用，请核对 [Windows Hypervisor Platform](https://developer.android.com/studio/run/emulator-acceleration)。等设备启动完成后，使用上方列表中对应模拟器或已开启 USB 调试并授权的开发机序列号。

```powershell
$serial = Read-Host 'Target serial'
$apk = '.\app\build\outputs\apk\debug\app-debug.apk'
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs $apk
adb.exe -s $serial install -r $apk
adb.exe -s $serial shell am start -W -n dev.sleepdoctor.app.lab/dev.sleepdoctor.app.MainActivity
adb.exe -s $serial shell dumpsys package dev.sleepdoctor.app.lab
```

调试包仅供开发测试。请勿提交音频样本、用户数据、签名私钥或本机 SDK 配置。

## 数据流

[MainActivity](app/src/main/java/dev/sleepdoctor/app/MainActivity.java) 负责确认、授权及展示。[NightService](app/src/main/java/dev/sleepdoctor/app/NightService.java) 读取 16 kHz 单声道 PCM16，交给 SoundMeter 和 [EventDetector](core/src/main/java/dev/sleepdoctor/core/EventDetector.java)。音频不落盘，私有 SharedPreferences 保存摘要。停止后释放麦克风和推理引擎。[Updates](app/src/main/java/dev/sleepdoctor/app/Updates.java) 只处理手动更新，不读取摘要。

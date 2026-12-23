# 0.2.0-gray.1 验收记录

2026-12-22，Windows 11、WHPX、Android Emulator 37.3.10，AOSP x86_64。灰测包名 dev.sleepdoctor.app.gray，versionCode 3。结论为**可开展本地小范围功能灰测**。本次没有实体手机电池测量，也没有真实睡眠标注样本，无法给出整夜耗电或识别准确率承诺。

[安装与复测](gray.md) · [首页](screenshots/gray-home.png) · [监测中](screenshots/gray-active.png) · [报告](screenshots/gray-report.png) · [助眠声](screenshots/gray-relax.png) · [更新提示](screenshots/gray-download.png)

## 自动化与集成

| 项目 | 结果与边界 |
| --- | --- |
| 核心测试 | 11/11 通过。7 项 PCM 统计、短读、断流、满幅及 8 小时合成计数，4 项门控、动态分帧、模拟分类分数及事件合并。8 小时测试是加速处理样本 |
| Android 构建 | assembleGray、lintGray 通过。0 错误，2 条依赖版本更新提醒（AGP 和 LiteRT）。灰测包未启用调试，v2 签名有效 |
| 设备授权与采集 | Android 8.0 和 14 的系统权限界面、启动前台服务、息屏、返回后停止、报告展示、删除通过。设备关闭主机音频输入 |
| 助眠声 | 两个系统分别选择潮汐和细雨、设置 15 分钟、确认服务互斥、锁屏维持播放和手动停止。未等待完整的 15、30、60 分钟和自动淡出，未人工评价听感 |
| 回环服务 | Node 测试覆盖版本清单、下载字节、拒绝 POST、未知路由和包摘要异常。仅监听 127.0.0.1:18435，实际 HTTP 下载结果与已签名产物 SHA-256 一致 |
| 版本升级 | Android 8.0 从签名相同的 code 2 候选包检测到 code 3。选择 Downloads 后应用校验并保存，设备文件摘要与电脑一致。随后 adb install -r 覆盖升级成功，未自动点击系统安装器。两台设备均验证已是最新和断开端口转发、冷启动时的离线提示 |
| 模型集成 | 测试 APK 调用实际 SoundModel、YAMNet 和 LiteRT。96.8 秒 Windows 合成人声（同一段重复 10 次）在两台模拟器均运行 99 次推理，各得到 1 段连续人声、0 段鼾声和咳嗽。CPU 时间分别为 120 ms、144 ms，仅统计离线处理阶段，未计入模型初始化、系统采集或播放。真人鼾声、梦话与咳嗽的误报和漏报仍待验证 |

## 后台资源

保持锁屏，按相等时间间隔采集四次进程 CPU 计数及 dumpsys meminfo，确认前台服务仍在，系统显示 Asleep。CPU 百分比按单核计算，使用 100 tick/s 估算（API 34 getconf CLK_TCK 返回 100，API 26 无 getconf 命令，使用同一假设）。内存采用 PSS，单位 KiB。

| 模拟器 | 采样区间 | 进程 tick 增量 | 平均单核 CPU | PSS 样本 | 结束时报告 |
| --- | ---: | ---: | ---: | --- | --- |
| Pixel / API 26 | 101.00 秒 | 39 | 0.39% | 38107、37579、37663、37589 | 122 秒，推理 0/125 窗 |
| Pixel 6 / API 34 | 91.15 秒 | 32 | 0.35% | 45538、45067、44731、44727 | 102 秒，推理 0/105 窗 |

两次低音量输入均被门控跳过，未观察到进程忙等或持续内存增长。此处未计算 AudioIn、系统音频栈、麦克风硬件及其他进程的能耗。模拟器有虚拟电源，不能将 CPU 百分比换算成电池百分比。高噪声下模型可持续触发，需要另测。真机建议按[原测试计划](verification.md)做整夜空闲、播放、采集与模型对照。

## 环境问题

Android 14 模拟器使用 SwiftShader 时，Windows 记录两次 QEMU 进程异常退出，单独运行也复现。改为单台 AVD、宿主 GPU、禁用 Vulkan 后，完成上述测试，应用 crash 缓冲区未见异常。此结果不证明模拟器长期稳定。复现命令如下。

```powershell
. .\scripts\env.ps1
Start-Process -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList '-avd sleepDoctor_API_34 -port 5582 -memory 2048 -cores 2 -no-window -no-boot-anim -no-snapshot -gpu host -feature -Vulkan -no-audio' -WindowStyle Hidden
```

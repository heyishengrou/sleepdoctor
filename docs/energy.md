# 夜间耗电记录与验证

## 用户能看到什么

在“设置”可开关“记录监测期间的整机电量”，默认开启，从下一次监测起生效。声音片段仍须当次手动勾选。结束后打开“夜间报告”，或从日历选择过去的监测，点“电量详情”查看曲线。薄荷色对应未接电，橙色对应接电或切换。轻触曲线可查看最近一次采样的时刻、电量、供电状态与电池温度。统计和曲线保存在本机，删除报告会一并删除电量记录和片段，保留独立打卡。升级前的报告不会补造数据。

“查看采集情况”列出采样次数、模型、音频采集时长占比、全零时长、应用进程 CPU 用时以及推理次数。只在硬件提供读数时显示电荷量、电压与电流。应用进程的 CPU 用时包含同一进程的其他工作。采集时长占比按收到的 PCM 样本数与监测时长估算，含全零输入，不能证明睡眠质量、有效人声或麦克风未受遮挡。

本版测量整台设备的变化。系统、网络、其他应用和温度都能影响读数。没有为睡眠监测分摊单独的耗电量，也未依据掉电自动改变识别灵敏度。电量记录不参与睡眠评分。关闭开关不影响声音识别或打卡。

## 读数规则

- 监测启动、结束和约每 5 分钟记录一次。复用已有约 30 秒的音频保存点。插拔电源、进入省电模式后在下一次保存点补记，短暂插拔也会使对应区间失效。采用单调时间，避免校时造成负时长。电池温度是采样最高值，不能代表两个采样点之间的真实峰值。
- 两端均未接电且中间没有切换事件才计入放电时长。累计合格时长达到 1 小时、且电量确有下降，才按合格区间累计下降的百分点除以小时数计算。接电段和切换段从分子、分母一起剔除。电量刻度不变不能推断零耗电。
- 报告中断、首尾缺失、相邻采样间隔超过 335 秒、时间倒退、电源未知、电量无效或未接电时回升都会停用降幅估算。仅一个点不画曲线。电荷计数器回升或缺失时单独停用 mAh 估算。
- [PowerMonitor](../app/src/main/java/dev/sleepdoctor/app/PowerMonitor.java) 只在已有的麦克风前台服务内工作，无额外唤醒锁、定时唤醒、联网或后台常驻服务。电量写入失败时停止本次附加采集，保留声音主流程。[PowerTrace](../core/src/main/java/dev/sleepdoctor/core/PowerTrace.java) 计算可用区间。[NightBook](../app/src/main/java/dev/sleepdoctor/app/NightBook.java) 将 SQLite 从 v1 升至 v2，只增加带外键的 power_point 表。
- 使用 Android [电池状态广播](https://developer.android.com/training/monitoring-device-state/battery-monitoring)和 [BatteryManager](https://developer.android.com/reference/android/os/BatteryManager)。电荷量由 μAh 换算为 mAh，电流由 μA 换算为 mA，正值充入、负值放电。平均电流的统计周期由硬件确定。厂商未提供的指标按缺失处理，旧系统返回的无效零值也会被过滤。
- Android 8 起使用 [PowerManager](https://developer.android.com/reference/android/os/PowerManager) 的省电状态，Android 10 起按能力附加系统热状态监听。电池温度与系统热状态分开呈现。通过 [Process.getElapsedCpuTime](https://developer.android.com/reference/android/os/Process#getElapsedCpuTime()) 计算应用进程 CPU 用时。应用不依赖 root、私有内核节点或豁免系统省电策略。

## 前期调研与复用

先查 Android 电池监控应用，再查温度、充放电状态和系统事件库，交叉检查 GitHub 仓库、代码与 Android 官方文档。

| 候选及查阅的源码版本 | 可参考部分 | 本版取舍 |
| --- | --- | --- |
| [greenhub-project/batteryhub](https://github.com/greenhub-project/batteryhub/blob/ed2fdf83b5d795956302b4f261a0e29ac2240c67/app/src/main/java/com/hmatalonga/greenhub/managers/sampling/DataEstimator.java) | 独立电池监测应用的状态与用电估算 | 仅参考采样思路。睡眠报告需要关联本次监测，明确剔除接电、缺测和恢复区间。 |
| [pwittchen/RxBattery](https://github.com/pwittchen/RxBattery/blob/bfd12793c6dae460ccb9eb3db56f4014bd26fb62/library/src/main/kotlin/com/github/pwittchen/rxbattery/library/RxBattery.kt) | 通过系统广播获得电池事件 | 复用系统事件机制，直接绑定已有服务生命周期，无需引入响应式运行库。 |

BatteryHub 的[发布页](https://github.com/greenhub-project/batteryhub/releases)列有 v1.2.0，取样的主分支提交为 v1.2.x 更新。[AndroidUnitTest](https://github.com/greenhub-project/batteryhub/blob/ed2fdf83b5d795956302b4f261a0e29ac2240c67/app/src/test/java/com/hmatalonga/greenhub/AndroidUnitTest.java) 仅展示 Mockito 用法。RxBattery 的[发布页](https://github.com/pwittchen/RxBattery/releases)列有 0.1.0，查阅的主分支提交合并了 Mockito 依赖更新。[RxBatteryTest](https://github.com/pwittchen/RxBattery/blob/bfd12793c6dae460ccb9eb3db56f4014bd26fb62/library/src/test/kotlin/com/github/pwittchen/rxbattery/library/RxBatteryTest.kt) 验证广播接收器和回调。上述测试均无法覆盖整夜录音、充电剔除和进程恢复，因此单独构建本项目测试。

两个项目的源码许可均为 Apache-2.0。本版自行编写实现，未打包候选项目的代码、资源、数据或依赖。沿用原有模型、识别阈值、采样率与检查点周期。

## 真机验收方法

1. 同一台设备和版本交替测量锁屏空闲、默认 YAMNet 监测和关闭电量记录的监测。另测实验模型 CED-tiny。尽量保持起始电量、环境温度、麦克风位置、网络、系统省电策略、声音输入和片段设置一致。固定每轮时长并轮换先后顺序。记录机型、系统、版本和模式。
2. 先跑 1 小时确认采集，再做至少 3 组同机等长的整夜配对。首选完全断开 USB 和调试连接，从夜间报告读取整机降幅，另记待机组开始、结束电量。若要求自动检查服务状态，使用开发设备上已授权的无线 ADB 与下述只读采样。调试自身会带来开销，所有配对组要使用相同方法。
3. 逐对计算“监测期间整机百分点/小时 − 空闲期间整机百分点/小时”，汇报中位数及范围。记录无变化、升高、接电或异常的组数和原因。另比对采集时长、全零输入、温度、识别事件及漏检，避免用少录音换取表面降耗。差值仍包含环境噪声。精细分析可用兼容设备的 [Android Studio Power Profiler](https://developer.android.com/studio/profile/power-profiler) 对齐设备功耗与应用活动。
4. 新的节电算法仅在独立实验中比较。同一批音频进行回放，结合真实设备的增量耗电、热状态和采集完整性，达到事先约定的识别和续航要求后再决定是否启用。

```powershell
. .\scripts\env.ps1
adb.exe devices -l
$serial = Read-Host 'Wireless ADB device'
# 先停止监测和助眠声，锁屏后在电脑上执行
node.exe benchmarks/power/measure.mjs --serial $serial --mode idle --seconds 3600
# 在手机启动监测并锁屏，再执行下行
node.exe benchmarks/power/measure.mjs --serial $serial --mode active --seconds 3600
```

[只读工具](../benchmarks/power/measure.mjs) 默认每 300 秒检查一次，原始汇总保存在 .local/power。它不启动录音、不复位电池、不修改设备设置，不保存设备序列号、录音或原始系统转储。需要在手机上手动选择模型并自行记录实验分组。模拟器、电池模拟状态、充电、锁屏状态异常、服务变更、读数回升和过短时段不输出有效降幅。采样只能证明检查时刻的状态，短暂接电还需核对应用报告。执行中断时只保留已采集行。

## 自动化复测

下列设备集成、界面场景与锁屏长测仅允许使用专用模拟器。先完成灰测包的首次麦克风、通知授权，停止监测和助眠声，保持电量记录开启。长测会生成本地报告，测试中请勿操作该模拟器。若宿主机被强制关机或测试被外部杀死，请在该模拟器执行 `adb.exe -s $serial shell dumpsys battery reset` 恢复系统电池状态。

```powershell
. .\scripts\env.ps1
.\gradlew.bat --offline -PcoreOnly :core:test --rerun-tasks
node.exe --test server/gray.test.mjs scripts/repo-results.test.mjs benchmarks/power/measure.test.mjs benchmarks/power/compare.test.mjs
$serial = 'emulator-5582'
.\benchmarks\power\probe.ps1 -Serial $serial -Offline
.\benchmarks\power\scenarios.ps1 -Serial $serial
# 以下热状态模拟只在支持相应 shell 命令的 Android 10 及以上测试设备运行
.\benchmarks\power\thermal.ps1 -Serial $serial
.\benchmarks\power\soak.ps1 -Serial $serial -Hours 8
.\benchmarks\power\soak.ps1 -Serial $serial -Hours 8 -Mode control
```

- [设备集成测试](../benchmarks/power/probe.ps1) 使用独立测试应用，构造 v1 历史、打卡和片段，验证 SQLite 升级、采样去重、删除关联数据、曲线点选及中断显示。8 小时示例曲线的 97 个点为合成样本。
- [界面场景测试](../benchmarks/power/scenarios.ps1) 使用灰测包测试切换接电、关闭记录、强制停止后恢复。会新增测试监测并强制结束测试应用进程。只能在无活跃监测的专用模拟器上执行。
- [热状态测试](../benchmarks/power/thermal.ps1) 在 Android 14 测试模拟器上用 CED-tiny 运行，短暂模拟省电模式和中等热状态，确认恢复正常后报告仍保留峰值。结束时复位模拟器电池、热状态、省电开关和模型。若测试被外部杀死，可在同一测试模拟器执行 `adb.exe -s $serial shell cmd thermalservice reset` 和 `adb.exe -s $serial shell cmd power set-mode 0`，再复位模拟电池。
- [锁屏长测](../benchmarks/power/soak.ps1) 在实际签名包中通过界面启动麦克风监测，不保存片段。每五分钟读取一次前台服务、进程、内存和锁屏状态。按真实经过时间运行，测试电量每小时人为降低 1 个百分点，结束后检查报告并复位。control 模式临时关闭电量记录，其余条件保持一致，完成后恢复原设置。测试只用于验证功能、稳定性和显示。模拟器无法测得手机的真实掉电速度。

同一 API 的两台模拟器可用 `-RunId` 指定实验编号。第一轮 A1 开启记录、B1 关闭，第二轮交换开关，A2 关闭、B2 开启。对应开关用 `-Mode measure` 和 `-Mode control`。同一轮尽量同时开始，保持模型和时长相同。每次结束后看是否输出电池复位以及成功退出。使用 `node.exe benchmarks/power/compare.mjs <A1.jsonl> <B1.jsonl> <A2.jsonl> <B2.jsonl>` 汇总。要求设备支持 `getconf CLK_TCK`。工具会拒绝缺少检查点、锁屏异常、时钟异常和实验条件不一致的记录，输出两组进程 CPU 百分点差及平均值。PSS 受到模型缓存、近期操作和虚拟机内存管理影响，需结合时间序列查看。

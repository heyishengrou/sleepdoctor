# sleepDoctor 技术调研与首版决策

## 0.8 睡眠周期和睡眠分期预研

[数据来源、开源规则、手机音频研究及验证计划](v0.8-sleep.md)说明如何区分设备记录、手机估计与未知时段。当前只提供使用示例数据的交互预览。

## 0.5.0 夜间电量与采集完整性

[开源项目比较、平台能力与真机测试方法](energy.md)记录 BatteryHub、RxBattery 的源码、许可和取舍。沿用既有麦克风前台服务，在音频检查点内采样。Android 8 及以上使用公开接口，Android 10 起按能力附加热状态。识别模型、阈值与声音片段策略保持不变。

## 0.4.0 界面与声音回放

本轮以“鼾声 梦话”、`snoring "sleep-talking"` 和 `sleep diary android` 补查完整应用，再用代码搜索定位时间轴。对照 [Sleep Secret 的五张界面截图](https://github.com/14790897/sleep-secret/tree/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/fastlane/metadata/android/zh-CN/images/phoneScreenshots) 和[声音时间轴](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/lib/ui/core/widgets/sound_timeline.dart)，参考其底部导航、记录列表与趋势分区。[SnoreLab 产品说明](https://www.snorelab.com/how-snorelab-works) 展示了回听代表性样本、次日主观感受和跨夜比较的交互。

保留本项目的月色湖景、模型接口和前台监测服务。自行实现原生 Android 日历、图表、界面、窗口拦截和 SQLite 存储，没有复制外部界面资产或应用代码。时长参考和检测边界见[睡眠日历与报告](sleep-journal.md)。下文保留早期版本的决策。

本文记录 0.1.0 开发前的调研。0.2.0 已接入本地版本服务、内置 YAMNet 模型和助眠声音。实际功能与测试范围见[灰测说明](gray.md)。

调研日期 2026-12-22。按开发者自用的 Android 手机应用评估，所在地与公开分发地区尚未指定。以下将实施建议与实验结果分开，运行记录见 [验证计划](verification.md)。

## 2026-12-22 开源项目补查与复盘

初次调研找到了 DeltaSleep 等参考项目，漏掉了更接近本需求的完整应用。复查时发现了三个具体问题。

1. GitHub 连接器的仓库名字段是 `repository_full_name`。上次直接取 `full_name` 和 `description`，得到 `[[null,null]]` 后没有回看原始结构。重跑原查询 `sleep tracker android snore`，同一页有 1 条可用结果 [SleepLab](https://github.com/lordyhas/SleepLab)。这解释了该条记录丢失的原因。
2. 原查询同时限定平台和多项功能。网页检索侧重英文 Android 替代品和模型，遗漏了中文“梦话”和英文“sleep talking”等描述。改用 `"睡眠" "端侧"` 和 `snoring "sleep-talking"`，各自返回的第一页都有 9 条，分别包含 Sleep Secret 和 SnoreLore。修字段本身找不回原查询未返回的项目。用 `鼾声 梦话` 还查到 [TaoSheng](https://github.com/0xCoach/TaoSheng) 和 [SleepSense-Android](https://github.com/ACLE6263/SleepSense-Android)，这两项仅列为候选，未引入代码或资源。页内数量仅反映查询当时的结果。
3. 原流程没有规定异常结果如何重查，也没有把“找到仓库”与“验证能复用什么”关联起来。现已在 [AGENTS.md](../AGENTS.md) 增加跨语言检索、异常重查、许可分项核对和样本分组要求。[解析脚本](../scripts/repo-results.mjs) 保留无描述的仓库并生成链接，遇到错误响应或损坏的名称会失败。空页会提示换词检索。[回归用例](../scripts/repo-results.test.mjs) 覆盖接口差异、重复仓库、空页和错误。

| 复查项目与固定版本 | 源码证据 | 本次决定 |
| --- | --- | --- |
| [Sleep Secret · 11c73b1](https://github.com/14790897/sleep-secret/tree/11c73b1d3a336b9bce9217d3df2f33da3b8209b2) | [窗口配置](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/lib/domain/analysis/analysis_config.dart)、[推理实现](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/lib/data/services/onnx_classifier_service.dart)、[类别表](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/assets/models/sleep_class_map.json) | 复用 CED-tiny 的 ONNX 导出和测试音频，按接口独立编写 Java 适配器。应用代码为 GPLv3，未并入。模型、音频与应用代码分别核对，见[上游声明](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/THIRD_PARTY_NOTICES.md)。 |
| [SnoreLore · 17a7134](https://github.com/davenicoll/snorelore/tree/17a7134c66c02548889c9485692fe75a0d697ee6) | [分类器](https://github.com/davenicoll/snorelore/blob/17a7134c66c02548889c9485692fe75a0d697ee6/lib/services/classifier_service.dart) 使用 YAMNet 与 Silero VAD | 可参考如何补充人声检测。检查的版本中未找到明确的应用代码许可，未复制代码。 |
| [DeltaSleep · 4b92c3f](https://github.com/ntufar/DeltaSleep/blob/4b92c3f46328fd36a1eadb0064e83ecaa8360954/dsp/src/snore.rs) | MIT，按能量及 20–300 Hz 频带占比判断疑似鼾声 | 可作为低计算量候选，单独使用不能覆盖本次人声目标。 |

[实测结果和限制](audio-ab.md) 支持继续使用 YAMNet 灰测，另保留 CED 实验包。以下保留 0.1.0 的历史决策。

## 建议先做什么

先在一台手机上验证“用户主动开始 → 锁屏持续采集 → 手动停止 → 查看及删除本地摘要”。如果采集不稳定，优先处理权限、静音和中断，不要用模型填补缺失数据。后续把舒缓声音作为独立播放模式，最后再引入鼾声模型或手表数据。最初采用原生 Java、独立 JVM 计算模块，无需服务器、账户、JS 桥或联网权限。

### 权限与设备差异

| 场景 | 实现决策 | 失败或拒绝时 |
| --- | --- | --- |
| 首次使用 | 启动时不索权。点击声音监测后说明环境音、同住者隐私、保存内容和停止方式，再请求 RECORD_AUDIO | 允许返回和使用其他功能，永久拒绝时由用户主动打开设置 |
| 进入后台 | 在页面仍可见且已授权时启动服务，立即展示前台通知。声明 FOREGROUND_SERVICE，API 34+ 使用 FOREGROUND_SERVICE_MICROPHONE 及 microphone 类型 | 捕捉启动拒绝和权限异常，报告失败并释放资源。禁止开机、闹钟、后台任务自行开启麦克风 |
| 通知 | Android 13+ 解释 POST_NOTIFICATIONS 并提供带停止按钮的通知。拒绝通知不会自动阻止前台服务，仍须构造前台通知 | 产品可以要求有可见停止入口才开始，应用内始终提供停止 |
| 静音与抢占 | 区分铃声静音、媒体音量、系统麦克风开关、通话和其他录音。读取错误、连续全零、时间缺口各自统计 | 全零标记“输入待确认”。无有效数据时不报告安静或睡眠时长。服务被用户停止后不自动恢复 |
| 手机与手表 | 首选手机读取用户已授权的 Health Connect SleepSessionRecord，按数据来源去重，保留原始时间和时区。无阶段时只显示来源和起止时间 | 检查服务可用性、READ_SLEEP 和来源是否写入。Wear OS 原生采集需逐设备查询 Health Services 能力，不假定所有手表都有分期 |
| 其他平台 | iOS 另评估 HealthKit 的 HKCategoryValueSleepAnalysis 和音频会话。国内厂商手表先核查可导出接口 | APK 只覆盖 Android，模拟器不能证明厂商后台策略或手表数据可用 |

依据包括 [Android 前台服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types#microphone)、[后台启动限制](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)、[通知权限](https://developer.android.com/develop/ui/compose/notifications/notification-permission)、[音频输入竞争](https://developer.android.com/media/platform/sharing-audio-input)、[用户停止服务](https://developer.android.com/develop/background-work/services/fgs/handle-user-stopping)、[Health Connect 睡眠记录](https://developer.android.com/health-and-fitness/health-connect/features/sleep-sessions)、[Wear OS 能力检查](https://developer.android.com/health-and-fitness/health-services/compatibility) 和 [Apple HealthKit](https://developer.apple.com/documentation/healthkit/hkcategoryvaluesleepanalysis)。

### 参考项目甄别

按公开仓库的 README、许可证标识和平台文档筛选，未安装第三方 APK，未对第三方实现做源码审计、临床验证或性能复测。仓库的许可证不自动覆盖音频、模型和训练数据。引入代码前还要锁定提交并复核对应文件。

| 项目 | 证据与价值 | 取舍 |
| --- | --- | --- |
| [DeltaSleep](https://github.com/ntufar/DeltaSleep) · MIT | 16 kHz 音频、30 秒聚合、无联网权限，最贴近夜间采集需求 | 参考内存处理和隐私检查。Rust/NDK 增加首版构建复杂度，音频启发式分期缺少本项目验证 |
| [Somn](https://github.com/Vic-41148/somn) · GPL-3.0 | 加速度计路线，文档披露早期版本在 Android 14+ 的启动问题 | 借鉴回归场景。床头柜上的手机未必感知体动，暂不移植算法 |
| [Noice](https://github.com/trynoice/android-app) · GPL-3.0 | 多声源、独立音量和环境混音交互 | 仅参考操作流程。自备授权音源，优先用 [Media3 后台播放](https://developer.android.com/media/media3/session/background-playback) 处理媒体通知、音频焦点、倒计时和淡出 |
| [Android Health Samples](https://github.com/android/health-samples) · Apache-2.0 | Health Connect 和 Wear OS 接入范例 | 手表阶段优先参考，不作为鼾声或睡眠分期算法 |

### 端侧算法与报告边界

1. **信号质检**。首选 16 kHz、单声道、PCM16。按设备支持情况探测缓冲区和实际采样率。阻塞读取、复用数组，按实际读取长度传入 SoundMeter。每秒计算均方根，保存非全零秒数、全零秒数和最高一秒的 RMS dBFS。丢弃未满一秒的尾段。dBFS 是相对数字满幅的量，无法直接推算声压级或跨机型比较。8 小时原始 PCM 约 922 MB（16,000 × 2 × 28,800 字节），无需落盘。
2. **候选声音事件**。先做自适应噪声底与连续窗口门控，单独统计风扇、说话、音乐、双人同睡等误报来源。外放会污染输入，先让舒缓播放和监测互斥，再测试耳机与外放对照组。不能把房间内声音归因于某个人。
3. **模型试验**。[YAMNet 说明](https://raw.githubusercontent.com/tensorflow/models/master/research/audioset/yamnet/README.md) 给出 16 kHz 单声道、0.96 秒特征窗、50% 重叠、521 类。[官方标签表](https://raw.githubusercontent.com/tensorflow/models/master/research/audioset/yamnet/yamnet_class_map.csv) 包含 Snoring。实际输入长度按导出模型元数据确定。候选实现为 [MediaPipe Audio Classifier](https://ai.google.dev/edge/mediapipe/solutions/audio/audio_classifier) 和本地 TFLite 权重。先核实权重再分发许可、标签和摘要，比较常开与门控推理的召回率及每小时耗电；本次未引入模型。
4. **验证**。用取得授权的标注样本，按参与者和夜晚隔离训练、调参与测试集，同一录音的切片不能跨集合。先约定事件合并和匹配规则，再报告精确率、召回率、F1、每小时误报、低电量条件下的缺失率与推理耗时 P95。另列空调、外放、不同距离和不同手机结果。没有数据前不给准确率承诺。
5. **报告**。用单调时钟计时，保留起止时间及中断标记。将记录时间、有效采样时间、疑似事件与外部设备报告分开。消费级声音统计不能直接判定深睡、REM、呼吸暂停或疾病。参考 [美国睡眠医学学会立场声明](https://pubmed.ncbi.nlm.nih.gov/29734997/)。

### 低功耗与隐私

- 默认不上传、不保存原始音频、不打印样本或个人记录。仅在应用私有空间保存必要摘要，提供清除入口，限制系统备份。进程异常退出时将未完成的记录标为中断，不补齐整晚。不要把真实睡眠样本、签名密钥或设备标识放入 Git。
- 避免整晚亮屏、频繁刷新 UI、无条件唤醒锁和逐帧写数据库。比较一次性汇总与定期检查点的崩溃损失、耗电。单独测电池老化设备、厂商省电、低电和充电发热，不要求用户关闭系统保护。

### 安装及发布风险

- 开发阶段用调试签名 APK 安装到指定开发者设备。正式分发使用独立且可持续保管的签名密钥，确认正式包名及升级路径，保留版本号、签名证书摘要和 APK 校验值。不同签名不能直接覆盖原安装，避免为测试卸载含数据的应用。参见 [Android 签名](https://developer.android.com/studio/publish/app-signing) 与 [ADB](https://developer.android.com/tools/adb)。
- Android 8+ 通过文件安装时通常需要对具体来源授权。系统策略、厂商及地区可能另有限制。[Android 开发者验证](https://developer.android.com/developer-verification) 已列出分地区实施安排，发布前按用户地区和渠道复核。[非商店分发指引](https://developer.android.com/distribute/marketing-tools/alternative-distribution) 不保证任意设备都能安装。
- 若在中国境内提供 APP 互联网信息服务，按[工信部备案通知](https://www.miit.gov.cn/zwgk/zcwj/wjfb/tz/art/2023/art_920db564162e4312916a01bed6540ad8.html)核实备案责任。纯本地自测与公开联网运营应分开评估，不能凭 APK 直装推断豁免。若适用[个人信息保护法](https://www.cac.gov.cn/2021-08/20/c_1631050028355286.htm)，涉及可识别个人的医疗健康等敏感信息时应核实必要性、单独同意、影响告知与保护措施。系统麦克风授权无法替代业务告知。公开分发或增加诊疗用途前按目标地区另做合规审查。

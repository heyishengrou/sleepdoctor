# 鼾声与睡眠说话录音 A/B 实验

**后续版本**　[0.3.0-gray.1](releases/README.md) 已加入 CED-tiny 手动切换，默认保持 YAMNet。下文为接入前的实验记录。当前源码已包含固定权重，准备脚本校验随源码提供的模型，测试录音仍在本机按需下载。

2026-12-22，在 Android 14（API 34，x86_64）模拟器上运行。**保留 YAMNet 灰测，CED-tiny 仅作为独立实验包。** 两者都命中外部来源的 4 段鼾声，并在 1 段睡眠说话录音中检出人声。B 的额外命中来自上游预筛的录音及同源变体，回放开销更高。暂时没有充分依据更换默认模型。

[逐条结果 CSV](../benchmarks/results/android34.csv) · [单元测试结果](../benchmarks/results/core.txt) · [实验包界面截图](../benchmarks/results/ced-lab.png) · [调研复盘](research.md)

## 计分与结果

一段输入中出现至少 1 个目标候选事件算命中。对照组出现鼾声或人声就算误报。分母是输入条数，重复回放不增加样本量。没有逐秒人工真值，不能从这些结果推算事件级准确率或每晚误报率。

| 分组 | A · YAMNet | B · CED-tiny |
| --- | ---: | ---: |
| 外部鼾声，目标命中 | 4/4 | 4/4 |
| 论文睡眠说话录音，人声命中 | 1/1 | 1/1 |
| 上游筛选的鼾声，目标命中 | 2/3 | 3/3 |
| 上游带限加噪变体，目标命中 | 0/1 | 1/1 |
| 降至约 −60 dBFS 峰值，目标命中 | 0/2 | 0/2 |
| 对照，出现鼾声或人声误报 | 0/6 | 0/6 |

| 输入 ID | A 记录的事件 | B 记录的事件 |
| --- | --- | --- |
| oldman | 鼾声 13 | 鼾声 1 |
| tongue | 鼾声 27 | 鼾声 2 |
| human | 鼾声 9 | 鼾声 1 |
| mixed | 鼾声 4、咳嗽 1 | 鼾声 1、人声 1 |
| talk | 人声 8 | 人声 1 |
| snore01、snore02 | 各 1 次鼾声 | 各 1 次鼾声 |
| snore05 | 无 | 鼾声 1 |
| bandlimited | 无 | 鼾声 2 |
| oldman_low、talk_low | 均无 | 均无 |
| rain、rooster、gasp、app_waves、app_rain、silence | 均无 | 均无 |

- talk 来自[论文附带的睡眠说话录像](https://doi.org/10.1371/journal.pone.0083352.s004)，仅提取声音。整段约 57 秒，未对发声者和时刻逐一标注。检测器输出 Speech，不能判断说话人身份、入睡状态或是否在说梦话。电视和清醒交谈也可能触发人声。
- mixed 带背景声，额外的人声和咳嗽缺乏独立标注。表中保留这些事件，不把它们计入纯对照的误报率。
- oldman_low、talk_low 分别由 oldman、talk 按峰值等比例缩小至 PCM16 幅度 32。A 的门控跳过了全部窗口，B 分别实际推理 20 和 18 次，仍未命中。单纯去掉能量门控无法保证改善低音量识别。
- 上游对部分测试音频做过模型筛选，见 [Sleep Secret 说明](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/THIRD_PARTY_NOTICES.md)。bandlimited 由 snore01 派生。外部来源仅表示独立于本次上游测试集，无法排除与模型训练数据重合。

## 如何复用与比较

A 使用灰测路径中的 [YAMNet](../app/src/main/assets/NOTICE.txt) 与 LiteRT。B 直接采用 [Sleep Secret 的 ONNX 导出](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/app/assets/models/ced-tiny.onnx)，原始 [CED-tiny 权重](https://huggingface.co/mispeech/ced-tiny) 按 Apache-2.0 标注。独立实现的 [Java 适配器](../app/src/cedLab/java/dev/sleepdoctor/app/ModelProvider.java) 使用 ONNX Runtime Android 1.22.0，按上游接口读取已含 sigmoid 的 527 个分数。许可和来源随实验包放入 assets。

| 参数 | A | B |
| --- | --- | --- |
| 不重叠窗口 | 15,600 点，0.975 秒 | 48,000 点，3 秒 |
| 推理条件 | 自适应能量门控，触发后保留一个非零跟随窗口 | 所有非零窗口 |
| 鼾声、人声、咳嗽标签下标 | 38、0、42 | 43、0、47 |
| 每轮推理次数 / 总窗口数 | 419 / 660 | 199 / 208 |
| AB 顺序，累计回放耗时 | 0.675 秒 | 6.844 秒 |
| BA 顺序，累计回放耗时 | 0.671 秒 | 8.754 秒 |

[事件计数器](../core/src/main/java/dev/sleepdoctor/core/EventDetector.java) 使用相同的鼾声、人声、咳嗽阈值 0.40、0.55、0.50。相隔一个未命中窗口仍计作同一事件。不同模型的分数未经交叉校准，窗口长度也改变了事件合并的时间跨度。因此本次对比的是两套处理流程，不能根据 13 比 1 之类的事件数判断谁更准。

[Android 集成测试](../app/src/cedTest/java/dev/sleepdoctor/app/AudioComparison.java) 每段独立打开模型，以每块最多 4,000 个采样点输入相同音频，尾部统一补 3 秒静音使原音频末尾进入完整窗口。读取与监测服务共用的模型接口和摘要写入逻辑。每轮每组输入约 599.25 秒，另加尾部静音。CSV 的 wall_us 只计回放循环，排除模型加载、音频解码和摘要写入。cpu_us 只记录调用线程，短任务可能读到零。**模拟器耗时无法换算成真机整夜能耗。**

## 验证范围

- 核心 JVM 测试 15/15 通过。8 项检测器测试覆盖帧长、分块、门控、标签、阈值及事件合并，7 项电平统计测试包含八小时合成 PCM。八小时测试没有连续运行麦克风。
- Node 测试 4/4 通过，包含 3 项调研解析回归和 1 项回环版本服务测试。
- 17 个输入 × 2 套流程 × AB、BA 两种顺序，共 68 行。两种顺序的采样数、各类事件数、窗口数和推理次数完全一致。首轮探索后把外部目标命中和对照无误报写成回归断言。测试通过仍保留上述漏检。
- 另在模拟器中通过界面启动实验包、确认说明、授权、运行前台监测并停止。9 秒摘要显示 CED 完成 3/3 个窗口，监测服务已退出。录音回放直接输入 PCM，未经过手机扬声器、房间声学和真实麦克风。
- 已运行实验构建与默认 Debug、Gray 的 lint，默认 Debug 与未签名 Release 均构建成功。检查 APK 内容确认默认构建和原灰测包无 CED、ONNX Runtime 和测试 PCM。实验包含两个模型，日常监测只用 B，测试录音只进入临时测试 APK。
- 本机[实验 APK](../dist/lab/sleepDoctor-CED-lab.apk) 使用调试签名，包名为 `dev.sleepdoctor.app.lab.ced`，已通过 apksigner v2 验签。该次文件 SHA-256 为 `e2f013a426a96ed856f24171a0ad768c7d6751f0ad18ed8e5702fc922e6a8734`。没有替换原灰测包或更新回环发布清单。

## 数据出处与复跑

[样本清单](../benchmarks/sources.csv) 固定下载地址、原始文件 SHA-256、分组和目标。[准备脚本](../benchmarks/prepare.ps1) 同时校验项目自带的 YAMNet、潮汐与细雨文件。使用 FFmpeg 8.0 解码到 16 kHz 单声道有符号小端 PCM16。音频只在本机做回放，仓库保留来源和统计结果。

| 输入 | 作者、出处与许可 |
| --- | --- |
| oldman | Saaabaaato，[Snoring of old man](https://commons.wikimedia.org/wiki/File:Snoring_of_old_man.ogg)，CC0 |
| tongue | Langenbergstefan，[Tongue base snoring](https://commons.wikimedia.org/wiki/File:Tongue_base_snoring.ogg)，CC BY-SA 3.0 |
| human | Frank Schwichtenberg，[Schnarchen 01](https://commons.wikimedia.org/wiki/File:Schnarchen_01.ogg)，CC BY-SA 3.0 |
| mixed | Ziegler 等，[Snoring under severe sleep apnoea](https://commons.wikimedia.org/wiki/File:Snoring_under_severe_sleep_apnoea_-_1741-7015-9-17.oga)，CC BY 2.0 |
| talk | Uguccioni 等，[论文](https://journals.plos.org/plosone/article?id=10.1371/journal.pone.0083352)及 [Video S1 文件页](https://commons.wikimedia.org/wiki/File:Sleep-Related-Declarative-Memory-Consolidation-and-Verbal-Replay-during-Sleep-Talking-in-Patients-pone.0083352.s004.ogv)，文件页标注 CC BY 4.0 |
| 三段 snore、带限变体、雨声、鸡鸣、喘气 | [上游样本来源与作者清单](https://github.com/14790897/sleep-secret/blob/11c73b1d3a336b9bce9217d3df2f33da3b8209b2/scripts/test_audio_sources.json)，CC0 素材及其派生样本 |
| app_waves、app_rain、silence | 项目合成的潮汐和细雨，另生成 10 秒全零音频 |

在仓库根目录使用 PowerShell，需配置 Android 开发环境、Node、curl 和 FFmpeg。使用专用测试模拟器，以实际序列号替换示例值。首次运行需要联网获取模型、测试数据与构建依赖。缓存完备后可追加 `-Offline`。

```powershell
. .\scripts\env.ps1
adb.exe devices
node.exe --test scripts/repo-results.test.mjs server/gray.test.mjs
.\benchmarks\run.ps1 -Serial emulator-5582
```

[运行脚本](../benchmarks/run.ps1) 只对显式指定的模拟器安装独立实验包和测试包，结束后卸载含音频的测试包。新结果在 `.local\audio-ab\results\pairs.csv`，不会覆盖已归档的 CSV。仅实验构建启用 `-PcedLab`，默认构建无需下载 CED 或实验数据。

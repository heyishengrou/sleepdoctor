# sleepDoctor 0.5.0-gray.1 本地灰测

## 安装与检查更新

当前分发范围为本机和经 USB 调试授权的指定 Android 设备。服务只绑定 127.0.0.1，不向局域网或公网发布。Android 8.0 及以上，包名 `dev.sleepdoctor.app.gray`，版本号 6。可覆盖安装构建 3、4 和 5，与独立调试包并存。首次使用请打开带“灰测”标记的图标。[更新记录及验收结果](releases/README.md)

- [下载页](http://127.0.0.1:18435/) · [版本清单](http://127.0.0.1:18435/version.json) · [本地 APK](../dist/gray/sleepDoctor-0.5.0-gray.1.apk)
- 当前 APK 共 48,309,383 字节，SHA-256 为 `ac0aade05cb7d8779c121ea932d75d5e5ddd5e5aacd04781e01b8f4b15a85eba`。
- 灰测签名证书 SHA-256 为 `63c0448e7760a45b44f37994cd9e8c4dca4ffcafdb1e38a159a5eafeab7dae17`。首次安装前可用 apksigner verify --print-certs 核对。不要卸载已有版本以解决签名不匹配。

电脑上从仓库根目录启动 Node.js 24 服务。服务已运行时跳过启动命令，关掉服务后仍能离线监测。新版本构建后需重启服务，服务会重新验证 SHA-256 并一次加载整包。

```powershell
node.exe server/gray.mjs
```

在另一 PowerShell 窗口操作，指定已授权的开发机或模拟器。

```powershell
. .\scripts\env.ps1
adb.exe devices -l
$serial = Read-Host 'Target serial'
adb.exe -s $serial reverse tcp:18435 tcp:18435
adb.exe -s $serial install -r .\dist\gray\sleepDoctor-0.5.0-gray.1.apk
adb.exe -s $serial shell am start -W -n dev.sleepdoctor.app.gray/dev.sleepdoctor.app.MainActivity
```

手机浏览器此时也能访问同一回环地址。拔线、重启后可能要重新建立转发。未建立转发时，手机的 127.0.0.1 只指向手机自身。测试完可用 `adb.exe -s $serial reverse --remove tcp:18435` 移除。

旧版本从首页底部、新版本从“设置”点击“检查更新”。仅用户手动触发 GET /version.json 和 GET /sleepDoctor.apk。禁止重定向，拒绝错误包名、非递增版本、签名不同、长度或摘要不匹配的安装包。通过后才向选择的本地文件写入 APK。升级前请结束监测，用户手动打开文件完成安装。若系统要求“允许来自此来源”，请按设备规则决定是否授权。应用没有静默安装、远程执行代码或上传音频的接口。网络安全配置只为回环地址额外允许明文 HTTP，正式外部分发需要另外部署 HTTPS 和访问控制。

## 签名和发版

灰测密钥保存在 `D:\Appdata\sleepDoctor\signing`，不进入仓库。密码由当前 Windows 用户的 DPAPI 保护，仅构建期间传入进程。迁移或重装系统前请按密钥管理流程备份，不能仅复制加密口令到新用户。丢失签名密钥会影响覆盖安装。正式发布应另行规划签名与包名。

```powershell
. .\scripts\env.ps1
node.exe --test server/gray.test.mjs scripts/repo-results.test.mjs benchmarks/power/measure.test.mjs benchmarks/power/compare.test.mjs
.\scripts\build-gray.ps1 -Code 7 -Name '0.5.0-gray.2' -StageOnly
```

上例只在 dist/staged 生成候选包，实际使用下一个未占用的版本。完成验收后执行 `.\scripts\publish-gray.ps1` 提升同一份候选 APK，重启本机服务后执行 `.\scripts\verify-gray.ps1`，实际下载并校验签名、包名、构建号、清单、归档与哈希。省略 -StageOnly 会在构建后自动调用发布脚本。脚本校验签名、包名、版本递增、摘要和大小，保留旧 APK 并将清单归档至 docs/releases。dist 在 Git 忽略范围内，Git 记录源码与版本清单。本机签名文件和已发布的安装包要单独备份。

## 算法和隐私

构建 6 增加[整机电量记录](energy.md)，默认开启。在“设置”关闭后从下次监测生效。每 5 分钟左右采样，接电或切换区间单独标识，连续读数有效且未接电累计满一小时才可能显示每小时降幅。每夜统计保存在本机，随报告删除。旧历史保留，升级前的监测没有电量卡片。

从构建 5 开始，可在“设置”中轻触“识别模型”切换。YAMNet 为默认选项。实验模式 CED-tiny 每 3 秒分析一次，跳过全零窗口，实机整夜功耗尚未验证。选择会在本机保留，下次开始监测时生效。报告始终展示生成时所用的模型。两种模式均只运行一个模型，详见 [A/B 对比](audio-ab.md)。

内置 [MediaPipe 的 YAMNet](https://huggingface.co/litert-community/MediaPipe-AudioClassifier-YAMNet) 与 LiteRT 1.4.2，模型出处、摘要与许可在 [assets](../app/src/main/assets/NOTICE.txt)。每 15,600 个单声道采样点（0.975 秒）形成一个不重叠的窗口。声音门限采用慢速噪声底加 9 dB，限制在 −58 至 −32 dBFS。触发后额外保留一个非全零窗口，以下分数只作为灰测起点。

| 候选 | 标签 | 分数下限 |
| --- | --- | --- |
| 疑似鼾声 | Snoring | 0.40 |
| 夜间人声 | Speech | 0.55 |
| 疑似咳嗽 | Cough | 0.50 |

同类命中间隔至多一个漏检窗口时合并计数。不同类别可以重叠。全零时不调用模型，模型加载或运行错误会在报告中提示。门限可能遗漏轻声事件，环境噪声可能误报，也可能导致模型持续运行。统计存入本机历史，自动保存片段须每次主动勾选，详见[打卡、回放与隐私说明](sleep-journal.md)。无需把其他人的声音作为测试素材。助眠声使用 [本地合成脚本](../scripts/sounds.ps1) 生成，不与监测同时运行。

## 自动化复测

使用专用 AOSP 测试 AVD。脚本会新增监测，delete 会删除最近一次监测，请仅使用测试设备。monitor 需要从尚未授权的新装状态或已授权状态开始，若此前拒绝过通知请先核对权限。Windows 上需要 Python 3、Node.js、JDK 和 Android SDK。设备测试脚本只在模拟器上运行。模型测试使用 Windows 本机语音合成，不采集电脑麦克风。

```powershell
. .\scripts\env.ps1
.\gradlew.bat -PcoreOnly :core:test --rerun-tasks
node.exe --test server/gray.test.mjs scripts/repo-results.test.mjs benchmarks/power/measure.test.mjs benchmarks/power/compare.test.mjs
$serial = 'emulator-5582'
.\scripts\model-probe.ps1 -Serial $serial
python -X utf8 scripts/device.py $serial install
python -X utf8 scripts/device.py $serial check_version
python -X utf8 scripts/device.py $serial monitor
python -X utf8 scripts/device.py $serial music
python -X utf8 scripts/device.py $serial delete
```

若要验证新版本下载，在 install 前安装相同签名、较低版本号且具备更新页的灰测包，然后运行 update 模式，选择默认的本地 Downloads 位置。建议使用空白测试目录，避免系统自动重命名重复文件。模拟器截图和 CPU 采样输出到 .local。结果见[本轮电量与回归测试](power-results.md)和[早期基线](gray-results.md)。

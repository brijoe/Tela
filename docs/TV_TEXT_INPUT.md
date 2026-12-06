# 电视文字输入：统一粘贴

## 一条通道

中文、英文、邮箱、英文标点和 Emoji 全部使用同一个电视端粘贴助手。旧的 shell 文字注入、ASCII/Unicode 路由与百分号拆分逻辑已删除；`%s`、引号和空格都作为原文传输。

支持有效的单行 Unicode，最多 1024 个 UTF-16 单元；保留原文，不 trim、不规范化。拒绝空白、控制字符、U+2028/U+2029 和孤立代理项。

所有文字都必须由“粘贴到电视”按钮表达替换电视剪贴板的同意。手机输入法的“完成”只收起键盘；通用 IME Send 不会直接粘贴。仓库在进入发送任务前检查合法性和同意标志，没有英文特例，也没有失败回退。

## 电视端助手

[TelaTextHelper.java](../tools/tv-helper/TelaTextHelper.java) 编译为独立的 [tela-text-helper-v1.jar](../app/src/main/assets/tela-text-helper-v1.jar)，SHA-256 固定为 `b8f67579e4d8338e38540ef60fbc0ceb58cc008ad7d622440e275b25a024b304`。首次明确请求时按需校验/上传，使用独立且固定目标的 ADB 连接，处理一次请求后退出；不依赖开启投屏，也不改变原有按键通道。

UTF-8 文字通过有界 Base64 stdin 传输，不放在进程命令行或日志中。1024 个中文字符为 3072 UTF-8 字节，协议上限为 4096 字节。助手先准备已知剪贴板写接口、当前 Android 用户及输入注入接口，在准备、写前、写后检查 WRITE_CLIPBOARD AppOps。未知接口或权限拒绝时停止，不继续发送粘贴键；写后异常保守报告结果未确认。

只写本次文字，不读取、监听、保存或恢复原剪贴板；不安装、启用或切换电视输入法。写调用返回、权限与用户检查通过后请求 KEYCODE_PASTE down/up，ClipData 标记为敏感。接口依赖运行时隐藏 API，部分 ROM 可能不可用。

标准 setPrimaryClip 是 void，某些系统策略会静默拒绝；前后权限检查不能把写入和粘贴变为原子事务。因此回复仅称“粘贴请求已接受”，不回读内容或宣称目标输入框已经收到文字。接口和限制可参考 [Android 9 IClipboard](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-9.0.0_r61/core/java/android/content/IClipboard.aidl)、[Android 16 IClipboard](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-16.0.0_r1/core/java/android/content/IClipboard.aidl) 与 [Android 9 ClipboardService](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android-9.0.0_r61/services/core/java/com/android/server/clipboard/ClipboardService.java)。

## 窗口与使用

先选中电视上支持粘贴的可编辑输入框，再在手机输入并点击“粘贴到电视”。粘贴会替换电视剪贴板；部分自绘键盘、密码框或厂商搜索页可能不处理粘贴按键，英文也适用这一限制。

发送中禁编辑和重复发送；请求被接收后保留原文并提示查看电视。失败、取消、断线或未知响应均不自动重试。任务/切换门禁覆盖整个发送，连接与请求固定目标；若结果未确认，重试前需检查电视是否已经输入。

## 验证与发布

回归覆盖统一校验、所有字符类型的明确同意、Base64 原文往返、权限拒绝、未知响应和目标绑定。正式包的构建、签名、资产哈希与 R8 代理元数据检查由 [GitHub Actions](GITHUB_RELEASE.md) 执行；产物和签名信息见 [0.0.2 发布页](https://github.com/brijoe/Tela/releases/tag/v0.0.2)。

助手的编译与 DEX/哈希检查不能代替所有电视输入框的兼容性验收。仍不提供原子替换、内容回读或撤销已接受输入；不可确认时保留原文并提示人工查看电视。

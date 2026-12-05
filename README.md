<img src="docs/images/tela-icon.svg" width="88" height="88" alt="视控应用图标：深蓝主题的立体电视与遥控器" />

# 视控 · Tela

**简体中文** · [English](README.en.md)

视控（Tela）把 Android 手机变成电视的可视遥控器与管理工具。基于 **Kotlin + Jetpack Compose**，将电视画面、遥控按键、应用、文件和设备信息放在一个 App 中。

**当前版本：`0.0.1`（versionCode = 1），初始测试版本，兼容性仍在验证。**

应用图标采用与深色界面一致的「电视＋遥控器」造型，以深蓝、蓝紫和银白表现层次，薄荷绿点缀指示灯；同时提供 Android 自适应图标与 Android 13+ 单色图标。设计资源和验证范围见 [图标说明](design/README.md)。

## 界面效果

以下图片按当前实现的页面结构重绘，使用演示数据，**是 UI 布局示意图，不是实机截图**。点击图片可查看大图。

<table>
  <tr>
    <td align="center"><b>可视遥控</b><br/><a href="docs/images/ui-remote.png"><img src="docs/images/ui-remote.png" width="260" alt="可视遥控布局示意：画面预览和纯图标方向盘同屏" /></a></td>
    <td align="center"><b>应用与收藏</b><br/><a href="docs/images/ui-apps.png"><img src="docs/images/ui-apps.png" width="260" alt="应用页布局示意：搜索、收藏、筛选和应用图标" /></a></td>
    <td align="center"><b>多设备管理</b><br/><a href="docs/images/ui-devices.png"><img src="docs/images/ui-devices.png" width="260" alt="设备页布局示意：已保存电视、切换与管理工具" /></a></td>
  </tr>
  <tr>
    <td align="center"><b>电视文件</b><br/><a href="docs/images/ui-files.png"><img src="docs/images/ui-files.png" width="260" alt="文件页布局示意：共享存储、目录导航和文件列表" /></a></td>
    <td align="center"><b>电视信息</b><br/><a href="docs/images/ui-info.png"><img src="docs/images/ui-info.png" width="260" alt="电视信息布局示意：系统、内存、存储和当前输出" /></a></td>
    <td align="center"><b>安装前确认</b><br/><a href="docs/images/ui-install.png"><img src="docs/images/ui-install.png" width="260" alt="APK 安装确认示意：应用名、包名、版本、大小和目标电视" /></a></td>
  </tr>
</table>

底部保留 **遥控 / 应用 / 设备** 三个入口。文件管理、电视信息、诊断和 App 设置从设备中心进入。

## 已实现功能

| 功能 | 说明 |
| --- | --- |
| 可视遥控 | 用户主动开启电视画面预览，与纯图标方向键、确认、返回、主页、菜单、音量、电源和键盘同屏；竖屏按剩余高度分配空间，横屏左右分栏。 |
| 电视画面 | 通过 scrcpy 采集 H.264，手机使用 MediaCodec 解码。**仅画面，不采音频**；开启前不运行采集。 |
| 应用管理 | 读取真实名称、启动入口与 **256×256 图标**；搜索、用户/系统筛选、按电视收藏与本地缓存。 |
| APK 安装 | 选择文件后先在手机解析，显示名称、包名、版本、大小与目标电视；确认后才上传，上传和电视安装分阶段反馈。 |
| 文件管理 | 浏览共享存储和可访问 U 盘，上传/下载、真实字节进度、取消、新建目录、文件重命名，以及文件/空目录删除确认。 |
| 电视信息 | 读取设备提供的系统、CPU、内存、存储、当前 Android 显示输出和网络数据；未知字段标为“设备未提供”。 |
| 连接诊断 | 检查局域网权限、目标端口、ADB 响应与聚合助手准备状态；不把连接失败直接猜成电视关机。 |
| 多台电视 | 保存设备、别名和地址，每台独立收藏/画质；一次控制一台，有写入任务时阻止直接切换。 |
| 红外遥控 | 兼容红外发射器的手机可离线发送按键；当前仅附带小米电视码组，需验证具体机型。 |
| 中英文 | 简体中文 / English / 跟随系统，支持应用内切换。 |

### 日常体验

- 从后台返回先保留页面并轻量探活；同一电视控制连接失效时静默修复，不先跳连接页或清空应用列表。恢复失败在原页提示，应用图标复用缓存。
- 文件页在进程内按电视缓存最近访问的目录、列表和各自滚动位置，返回仍在缓存中的目录直接恢复，**不定时或后台刷新**；首次访问、手动刷新或目录修改后才按需读取。文件操作使用底部菜单，删除需核对文件与目标电视，确认成功后原地更新列表。范围与验收状态见 [文件页说明](docs/FILE_BROWSER.md)。
- 首次连接后后台校验助手哈希，缺失或不匹配才上传；不阻塞遥控等待全部图标。
- 卸载、清除数据、删除和覆盖都需要确认；系统应用不展示破坏性管理入口。

## 连接与使用

1. 手机和电视连接同一局域网。
2. 在兼容电视上开启开发者选项及 USB / 网络调试，具体入口取决于厂商系统。
3. 打开 Tela，选择发现的设备，或手动输入电视地址和经典 ADB TCP 端口。
4. 电视实际弹出调试授权时，确认目标可信并允许；可按需勾选“一律允许”复用身份。
5. 等待后台助手准备。需要看画面时，再点击开启预览。

默认端口通常为 `5555`，以电视实际配置为准。Android 17 手机还需允许 Tela 访问本地网络。

### 电视需要安装什么？

**不需要用户手动安装电视 APK，也不需要 Root。** 在用户完成 ADB 授权后，App 会自动将必要的临时助手上传至电视临时目录，并以已授权的 shell 身份运行：

- 应用助手读取名称、图标和启动入口。
- 输入助手复用按键通道，减少每次启动 `input` 进程的开销。
- 文件助手执行受限、白名单的共享存储操作。
- scrcpy 仅在用户开启画面时启动视频采集。

这仍然需要电视授权，不能绕过权限。断网或异常退出可能留下临时文件；不能承诺任何退出方式都立即清理。

## 安全操作与设备绑定

操作携带发起时的电视身份与连接代数。安装、传输、删除等长任务使用独立连接和任务门禁；切换电视前需要完成任务，或明确取消并等待清理，避免把旧操作发给新电视。

APK 上传最多等待 3 分钟，提交安装后最多等待 2 分钟。提交后断线、取消或未收到明确结果会显示“结果待确认”，**不自动重试，也不声称已经回滚电视安装**。

文件访问限定共享存储和可读外接卷，拒绝系统/应用私有路径、路径穿越和符号链接。上传先写临时文件，完整后提交；默认不覆盖。下载核对选中文件的路径、大小与修改时间。

## 构建

建议使用 **JDK 21**、Android Studio 或命令行 SDK，安装 **Android SDK Platform 37.1** 与 **Build Tools 36.0.0**。Gradle Wrapper 已包含在仓库中。

```bash
git clone https://github.com/brijoe/Tela.git
cd Tela
# 设置 ANDROID_HOME，或在未入库的 local.properties 中配置 sdk.dir
./gradlew :app:assembleDebug
```

调试产物：`app/build/outputs/apk/debug/app-debug.apk`。

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease
./gradlew :app:assembleRelease
```

Release 已开启 R8 代码精简，体积对比与遗留资源清理记录见 [安装包优化说明](docs/APK_SIZE.md)。本地默认产出未签名 APK；[GitHub Actions 发布流程](docs/GITHUB_RELEASE.md) 使用仓库 Secrets 中的长期项目密钥签名，并核对公开证书指纹。此前测试签名包与项目正式签名不同，通常不能直接覆盖；卸载会丢失本机 ADB 身份及部分状态。

SDK 路径、ARM64 主机构建和临时助手源码说明见 [构建说明](docs/BUILDING.md)。

## 技术与结构

- Kotlin 2.4.21 / AGP 9.4.1 / Gradle 9.6.1。
- Android `minSdk 26` / `targetSdk 37` / `compileSdk 37.1`。
- Jetpack Compose / Material 3、StateFlow、DataStore、dadb、MediaCodec、scrcpy-server。
- 单 Android module，按 feature 与 core 职责分包。

```text
Compose 页面 / ViewModel
    ↓
设备协调 / 任务门禁 / 应用、文件与信息仓库
    ↓
固定设备会话 / 助手校验上传 / ADB 传输
    ↓
已授权电视上的临时助手
```

详细依赖方向和生命周期规则见 [架构说明](docs/ARCHITECTURE.md)。

## 兼容范围与限制

- 主要验证设备为 MiTV-ANSP0 / Android 9，尚不代表其他品牌或系统版本均验收完成。
- 当前使用经典 ADB TCP；**不支持六位无线调试配对码**，也不是 Tizen、webOS 等电视的通用网络遥控协议。
- 电视文本输入目前仅支持英文字母、数字和空格；不承诺所有搜索框兼容。
- 受保护的影视内容可能无法采集；不提供音频、后台静默采集或反向画面触控。
- 文件管理不含断点续传、复制/移动、目录重命名或递归删除。手机文档提供方拒绝删除时，取消下载可能留下半文件。
- 文件检查与 ADB 传输不是原子文件描述符事务；不宣称能抵御已被恶意进程控制的电视。
- 系统回收整个 App 进程后，连接与内存目录缓存不能保留，需重新连接；磁盘图标缓存和保存身份可复用。
- 当前测试通过不等于多台实体电视、所有红外码组和全部文件提供方已完成端到端验收。

## 隐私与许可

项目没有必需的云账号或中继服务。应用清单和图标缓存在手机本地；视频由用户主动开启；ADB 身份保存在应用私有目录。复制设备摘要默认不包含 IP、MAC、序列号和调试授权信息。

Tela 原始代码的项目许可证**尚未指定**，不要从仓库公开状态推断许可。第三方组件继续适用各自许可证，完整来源与说明见 [THIRD_PARTY.md](THIRD_PARTY.md)，App 设置中也可查看开源许可通知。

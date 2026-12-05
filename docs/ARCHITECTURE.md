# Tela 1.4.0-rc1 架构与分层

## 结论

保留单个 Android app module，但按职责隔离；当前规模不为形式拆多个 Gradle module。此前确实存在 core 反向依赖 feature、设置页绕过任务直接断连、每页自行变更设备、传输取消影响整个父协程等问题，本轮已实际调整并加测试。不是宣称已经完成严格的 Clean Architecture：部分 Android 文档选择/格式化仍在 Compose 页面，文件浏览 UI 的状态逻辑可继续提取到 ViewModel。

## 依赖方向

```
feature/* Compose 页面 / ViewModel
    ↓ 用户意图、绑定设备的请求
core/data
    DeviceManager             选设备、重命名、忘记、自动恢复协调
    DeviceTaskRegistry        任务准入、进度、单项取消、取消并切换事务
    TvRepository              按键、文字、应用启动/安装/管理
    TvFiles                   文件读取、上传下载与受限修改
    TvInfoRepository          设备信息和真实连接诊断
    TvHelpers                 连接后准备、目录缓存、输入助手会话协调
    DeviceStore/Preferences   已保存设备、别名、每设备收藏与画质
    ↓
core/adb
    TvSession/TvBinding       当前连接、代数、固定目标、身份核验
    HelperInstaller/Deployer  内容寻址、校验、按需上传、完整后激活
    AdbSocketClient           有界握手与允许静止视频长时间空闲
    dadb                      ADB 身份、协议、原始流和同步传输
    ↓
电视端临时助手 / scrcpy
```

TvInfoParsers 与容量/显示模型已移到 core/data，不再由 core 导入 feature。未使用且未绑定设备的 shell/install/stream API 已从 TvSession 对外接口删除，避免后续新增页面绕开安全目标。

## 设备与任务边界

TvDevice 优先使用可读硬件标识的 SHA-256 建立稳定 id，不展示或导出原始序列号；不可读时诚实回退到 host:port。相同地址若解析为另一已知电视，连接被拒绝，不自动静默替换记录。修改设备地址保留已知 id 并核验，不能仅凭 IP 宣称是同一电视。

TvBinding = generation + immutable TvDevice snapshot。点击、文件选择、删除确认、安装确认捕获 binding；异步执行和结果发布核对 session.matches。新任务和长按旧任务不能在切换后落到新电视。

DeviceManager 是手动切换、断开、忘记和探活恢复入口。切换先停旧连接和视频，通过 DeviceTaskRegistry 门禁阻止在写入期间换电视。取消后切换使用单事务 cancelAndSwitch，等待任务内部 NonCancellable 清理完成才切换，不在 drain/switch 之间开放新任务。

DeviceTaskRegistry 每次 run 有独立子 Job，不注册 ViewModel 父 Job；cancel(id) 只影响该任务。终态在子任务及 finally 清理完成后发布。进度来自实际字节计数，不虚构速率或断点续传。

## 生命周期

Root 的全局设备 ViewModel 与应用生命周期分离。当前电视页面使用按 binding.key 创建的独立 ViewModelStore，换电视/会话即清理；仅 key(Composable) 不足以隔离 Android ViewModel，这点已修正。文件传输持有会话级 ViewModel scope，离开文件页仍可完成，设备页能看到任务；断开/换电视必须先处理任务。

DeviceManager 的连接保存过程在应用 operationScope 内执行，不会因连接页被新会话页面替换而中断保存设备记录。页面只等待结果并更新导航。

可视遥控默认不采集；只有手动开启才启动。退出遥控页/进入后台停止视频，Surface 重建只恢复此前已开启的预览意愿。视频与按键独立通道；LIVE 必须来自实际解码第一帧回调，错误遮住旧帧。视频握手始终有界，读取协议头后才允许空闲读取不超时，避免用静止电视画面误判断流。

## 文件安全与限制

手机从系统 OpenDocument / CreateDocument 获取用户选择的文件。电视端临时文件助手仅接受 roots/list/stat/stage/promote/mkdir/rename/remove 白名单，canonical 路径校验、拒绝穿越和 symlink，限定共享存储和可读 UUID U 盘，拒绝 Android/data、Android/obb 与修改根目录。

上传先同目录专用 .part，校验长度后提交；默认不覆盖，覆盖再次确认。下载前后比较选中文件 path/name/size/mtime，发生改变则失败。取消回调检查真实 task 子协程，而非外层仍活着的 UI context。provider 不允许删除时，手机半文件可能残留并明确说明。

局限：safe/stat 与 ADB push/pull 非同一 fd 原子事务，恶意电视本地进程仍可能制造 TOCTOU；size/mtime 不是内容哈希。目标是用户已信任的局域网电视，不宣称能抵御已被入侵的电视。没有递归删除、复制移动、目录改名、断点续传假入口。

## 存储与隐私

- ADB identity 存应用私有目录并复用；不上传云端。
- 自动备份和设备迁移敏感数据已禁用；换签名或卸载仍会丢数据，不能承诺跨签名保留授权。
- DataStore 保存设备别名、地址、每设备收藏/画质；真实图标按稳定 id、包与更新时间缓存。
- 复制电视摘要不含昵称、IP、MAC、序列号、授权内容；原始本机验证样本不公开发布。
- 临时 JAR 按内容哈希复用；清理只限 Tela 管理的精确文件，异常退出可能残留，下次连接校验复用。

## 构建与后续结构优化

Release 模式仍使用测试证书制作可覆盖安装候选包；正式密钥由项目所有者单独决策，不入仓库。当前 resource optimization 关闭以适配本机 ARM64 AAPT2，交付前实际检查 APK 清单和 resources.arsc。

可继续优化但不阻塞本轮：将 FileScreen 的文档选择/对话状态提为独立 state holder；将 TvHelpers 的应用 ZIP 缓存与输入会话进一步分离；把直接引用 AppContainer 的 feature 构造改为窄接口依赖。现阶段已优先修复会导致误操作或生命周期错乱的边界，而不是只换目录命名。

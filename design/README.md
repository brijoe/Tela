# Design archive / 设计档案

This directory keeps exploratory icon work and earlier screen prototypes. It is **not** a screenshot gallery or a promise that every interaction shown in an old prototype is implemented.

这里保留早期图标、页面和布局探索，部分文字/入口已被后续版本替代，不能作为当前 App 的验收结果。

## Current icon / 当前定稿图标

深蓝主题图标以电视和前景遥控器组成一个整体，保留银白机身与蓝紫屏幕的层次。配色对应 [Color.kt](../app/src/main/java/app/tela/ui/theme/Color.kt)：近黑背景 `#070A0F`、主蓝 `#6C8CFF`、紫色 `#8A6CFF`，薄荷绿 `#37D6B8` 仅用于遥控器指示灯。

The current icon combines a silver TV and a foreground remote, using Tela's dark blue and violet theme with a small mint indicator. The implementation includes separate adaptive foreground/background layers and a monochrome variant for Android themed icons.

- [当前图标 SVG / Current icon](../docs/images/tela-icon.svg)
- [Android 前景 / Foreground](../app/src/main/res/drawable/ic_launcher_foreground.xml)
- [Android 背景 / Background](../app/src/main/res/drawable/ic_launcher_background.xml)
- [主题单色 / Monochrome](../app/src/main/res/drawable/ic_launcher_monochrome.xml)

### Validation / 验证

Release 构建和随构建执行的 Lint Vital 已通过。已核对 APK 内电视与遥控器路径、主题色、四个独立渐变、圆形/普通 adaptive-icon 及单色引用、归档完整性和存储条目对齐。测试包保持 `app.tela`、`0.0.1`（versionCode 1）、非 debuggable，沿用此前测试证书并通过 v2/v3 签名检查。详细结果及 SHA-256 见 [测试包校验记录](icon/icon-release-check.json)。该记录对应本地测试产物，不代表已发布正式签名安装包。

Release build, Lint Vital, packaged icon resources/gradients, ZIP integrity/alignment, and v2/v3 signatures were checked. The test artifact uses the existing test signer. Installation and launcher appearance on a real phone have not been verified in this change.

独立 SVG 按常见的中央 72/108 裁剪区域绘制圆角预览，不是手机截图，实际遮罩由桌面决定。尚未完成本次安装包的覆盖安装和实机桌面验收。

### Earlier explorations / 早期探索

- [三种造型和配色探索](icon/icon-rich-options.svg)
- [早期简化图标对比](icon/icon-redesign.svg)
- [较早图标方案](icon/icon-final.html)

这些图稿保留为设计档案，不代表当前 Android 资源或桌面实测效果。


For the current product description and embedded UI illustrations, start with [中文 README](../README.md) or [English README](../README.en.md). Current illustrations use generic sample data and are explicitly labeled as layout illustrations rather than captured device screenshots.

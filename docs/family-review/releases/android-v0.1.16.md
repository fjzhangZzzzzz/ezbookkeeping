# android-v0.1.16

- 包名 `top.fjzhang233.books`
- versionCode `18`
- 上一正式版本 `android-v0.1.15`

## 更新内容

- 记账输入金额和流水金额共用系统默认数字字体、常规字重和字距，消除记账金额的窄体字效果。
- 保留记账金额 24sp、流水金额 16sp 的层级，并统一行高比例。
- 增加金额字体样式契约测试和 Android 界面验收规范，减少两处金额样式再次漂移。

## 验证范围

- Android 单测、Lint、Debug 构建和测试 APK 构建。
- Android 15 模拟器金额样式契约与记账保存反馈回归。
- 正式 APK、OTA 元数据和摘要由 Android Release workflow 生成及校验。

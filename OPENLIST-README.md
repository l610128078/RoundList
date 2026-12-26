# RoundList – Round Sync 的 OpenList 直连分支

本项目基于 [Round Sync v2.5.6](https://github.com/newhinton/Round-Sync/tree/v2.5.6)（commit `b0d1edbd67217fa6bdc10f0323b4739ff5beec4b`）。保留上游 GPL-3.0 许可证和贡献者署名，使用不同名称、图标及 Android 应用 ID；并非原作者的官方版本。

## 首次安装本版须知

2.5.6-openlist.2 起使用正式包名 `org.roundlist.openlist` 的首个维护版。之前的测试 APK 使用 `org.roundlist.openlist.debug` 及临时调试签名，因此本版是独立安装，而非覆盖旧测试版。原版 Round Sync 和旧测试版的数据不会被删除；先安装本版并确认使用正常，再由用户决定是否移除旧测试版。

## 使用方式

1. 安装 RoundList（不会覆盖原版 Round Sync）。
2. 展开左侧导航，选择 **OpenList 直连**。
3. 输入服务地址，如 `https://list.example.com` 或带子路径的 `https://host.example.com/openlist`、OpenList 用户名和密码；支持两步验证码。建议使用 HTTPS。HTTP 需要明确确认。
4. 浏览服务器目录，点击 **上传文件**，通过 Android 系统选择一个或多个本地文件。确认目标文件夹及远端文件名称后上传，可在上传前改名（不会修改手机原文件）。遇到同名文件时，默认正向按钮为 **保留两份**（自动加编号，例如 `base (2).apk`，仍禁止覆盖），也可选择 **跳过**，或核对服务器及完整路径后二次确认覆盖。取消和非重名错误均保留待重试文件。支持传输进度、取消和上传结果报告。
5. 上传完成直接选 **分享已上传文件**，或者勾选目录中的文件/文件夹后点击 **创建分享**。支持提取码、1/7/30 天或永久有效期、访问次数上限。创建后可复制链接或通过 Android 分享面板发送。
6. 也可以在手机文件管理器或其他应用选中 APK、照片、文档等一个或多个文件，从 Android **分享**菜单选择独立的 **上传到 OpenList**；登录（如果尚未连接），打开服务器文件夹，点击 **上传到此目录** 并核对服务器、账号和路径后确认。上传之前不会自动发送文件；成功后可以立即创建分享链接。非主动跳过的未上传成功文件会保留（活动仍在、权限有效时），可以再次尝试或取消；普通 RoundList 远端分享入口依然保留。文字和网址不是文件，无法读取或未授予读取权限的文件不会上传。
7. 分享由 OpenList 服务生成，删除/撤销已有分享可在服务器原生管理页面完成。分享功能需服务端开启且帐号有分享权限。仅服务器实际上传和创建链接成功才提示成功。

HTTPS 登录默认勾选「记住密码，下次自动登录」。服务器登录凭据（密码哈希）由 Android Keystore AES-GCM 加密，保存在本机不参与备份的私有目录；不保存明文密码、两步验证码或登录令牌。重新打开应用或系统分享入口时自动登录。若服务器要求两步验证码，需输入新验证码；登录失败可重新输入密码。退出账号或点击「清除记住的密码」即删除本地凭据及加密密钥。HTTP 连接不支持记住密码。Android 文件分享授权可能随原活动生命周期失效，若系统拒绝读取，请从文件管理器重新分享。上传是前台操作，测试版本暂不支持断点续传、后台任务和目录密码输入。原有 rclone 功能由 Round Sync 保持，不将 OpenList 账号写入 rclone 配置。

## API 和验证

直接使用 OpenList 官方接口：

- `POST /api/auth/login/hash`，`GET /api/me`
- `POST /api/fs/list`、`POST /api/fs/mkdir`
- `PUT /api/fs/put` 流式上传，UTF-8 URL 编码路径。每次正常上传和保留两份重试均为 Overwrite=false；仅用户对单个目标路径二次确认覆盖时为 true。
- `POST /api/share/create`，服务器返回 share ID，链接为 `<站点>/@s/<ID>`。依据当前用户的 base_path 格式构造分享文件绝对路径。

本地 OpenList **v4.2.10** 测试：用户名/密码登录，上传含中文/空格文件名，目录刷新，带提取码及访问次数的分享创建；匿名访问分享网页返回 HTTP 200，错误提取码拒绝、正确提取码返回原文件。模拟集成测试还覆盖子路径部署、OTP、禁止覆盖、进度、权限路径、过期时间、输入校验、退出后清空 token。本版新增系统分享入口测试，包含 APK MIME、单/多文件、ClipData 与 EXTRA_STREAM 去重、无授权、纯文字和批量上限，位于 app/src/androidTest。beta.3 模拟接口测试新增同名 APK、连续重名自动编号、重名与普通 403 权限错误的区分、改名、跳过、取消、明确覆盖和实际上传路径分享。beta.4 新增已保存哈希登录模拟测试，以及 Android Keystore 加密、重新实例化读取、随机 IV、绑定账号和服务地址、篡改拒绝和清除测试（后者须在 Android 设备或模拟器运行）。尚无 Android 真机联调。

## 构建

安装 JDK（17 或 21）、Android SDK 35、Build-tools 35.0.0、Go/NDK（按 gradle.properties）后：

```sh
./gradlew :app:assembleOssRelease
```

如仅使用上游 v2.5.6 官方 APK 中相同版本的 rclone 1.68.0 二进制，可避免重新编译四套 Go 原生库：

```sh
curl -fL https://github.com/newhinton/Round-Sync/releases/download/v2.5.6/roundsync_v2.5.6-oss-universal-release.apk -o upstream.apk
# 官方 APK SHA256: f6827968a7d234cd5440f5c5ccd37f944d4e96c33180ebecebbbe96992cdce2f
unzip upstream.apk 'lib/*/librclone.so' -d app
./gradlew :app:assembleOssRelease -PusePrebuiltRclone
```

Release 构建默认生成未签名 APK，由维护者使用独立私钥在源码树之外签名。原生库对应的上游 rclone 源码：[rclone v1.68.0](https://github.com/rclone/rclone/tree/v1.68.0)。使用源构建方式时无需下载 APK。测试类位于 tests/，本地 OpenList 服务仅用于自有独立测试环境。独立 OpenList 验证 APK 可通过 `preview/build.sh` 生成无签名安装包；它只包含 OpenList 页面，不包含 Round Sync 的其余功能。

## 上游署名

Round Sync by Felix Nüsse/newhinton，基于 RCX (x0b) 及 rcloneExplorer (Patryk Kaczmarkiewicz)。参见原始 README.md、LICENSE 和 LICENSE_rcloneExplorer-1.7.4。

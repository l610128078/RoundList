# RoundList – Round Sync 的 OpenList 直连分支

本项目基于 [Round Sync v2.5.6](https://github.com/newhinton/Round-Sync/tree/v2.5.6)（commit `b0d1edbd67217fa6bdc10f0323b4739ff5beec4b`）。保留上游 GPL-3.0 许可证和贡献者署名，使用不同名称、图标及 Android 应用 ID；并非原作者的官方版本。

## 使用方式

1. 安装 RoundList（不会覆盖原版 Round Sync）。
2. 展开左侧导航，选择 **OpenList 直连**。
3. 输入服务地址，如 `https://list.example.com` 或带子路径的 `https://host.example.com/openlist`、OpenList 用户名和密码；支持两步验证码。建议使用 HTTPS。HTTP 需要明确确认。
4. 浏览服务器目录，点击 **上传文件**，通过 Android 系统选择一个或多个本地文件。确认目标文件夹后上传；默认禁止覆盖同名文件。支持传输进度、取消和上传结果报告。
5. 上传完成直接选 **分享已上传文件**，或者勾选目录中的文件/文件夹后点击 **创建分享**。支持提取码、1/7/30 天或永久有效期、访问次数上限。创建后可复制链接或通过 Android 分享面板发送。
6. 分享由 OpenList 服务生成，删除/撤销已有分享可在服务器原生管理页面完成。分享功能需服务端开启且帐号有分享权限。仅服务器实际上传和创建链接成功才提示成功。

密码、令牌仅保留在本次连接中，不保存到配置文件；只记住服务器和用户名。重新进入直连页面需重新登录。上传是前台操作，测试版本暂不支持断点续传、后台任务和目录密码输入。原有 rclone 功能由 Round Sync 保持，不将 OpenList 账号写入 rclone 配置。

## API 和验证

直接使用 OpenList 官方接口：

- `POST /api/auth/login/hash`，`GET /api/me`
- `POST /api/fs/list`、`POST /api/fs/mkdir`
- `PUT /api/fs/put` 流式上传，UTF-8 URL 编码路径，Overwrite=false
- `POST /api/share/create`，服务器返回 share ID，链接为 `<站点>/@s/<ID>`。依据当前用户的 base_path 格式构造分享文件绝对路径。

本地 OpenList **v4.2.10** 测试：用户名/密码登录，上传含中文/空格文件名，目录刷新，带提取码及访问次数的分享创建；匿名访问分享网页返回 HTTP 200，错误提取码拒绝、正确提取码返回原文件。模拟集成测试还覆盖子路径部署、OTP、禁止覆盖、进度、权限路径、过期时间、输入校验、退出后清空 token。尚无 Android 真机联调。

## 构建

安装 JDK（17 或 21）、Android SDK 35、Build-tools 35.0.0、Go/NDK（按 gradle.properties）后：

```sh
./gradlew :app:assembleOssDebug
```

如仅使用上游 v2.5.6 官方 APK 中相同版本的 rclone 1.68.0 二进制，可避免重新编译四套 Go 原生库：

```sh
curl -fL https://github.com/newhinton/Round-Sync/releases/download/v2.5.6/roundsync_v2.5.6-oss-universal-release.apk -o upstream.apk
# 官方 APK SHA256: f6827968a7d234cd5440f5c5ccd37f944d4e96c33180ebecebbbe96992cdce2f
unzip upstream.apk 'lib/*/librclone.so' -d app
./gradlew :app:assembleOssDebug -PusePrebuiltRclone
```

原生库对应的上游 rclone 源码：[rclone v1.68.0](https://github.com/rclone/rclone/tree/v1.68.0)。使用源构建方式时无需下载 APK。测试类位于 tests/，本地 OpenList 服务仅用于自有独立测试环境。独立 OpenList 验证 APK 可通过 `preview/build.sh` 生成无签名安装包；它只包含 OpenList 页面，不包含 Round Sync 的其余功能。

## 上游署名

Round Sync by Felix Nüsse/newhinton，基于 RCX (x0b) 及 rcloneExplorer (Patryk Kaczmarkiewicz)。参见原始 README.md、LICENSE 和 LICENSE_rcloneExplorer-1.7.4。

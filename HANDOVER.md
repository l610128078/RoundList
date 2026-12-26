# RoundList 开发交接
更新时间：2026-12-26。仅维护 fork 的 `roundlist-openlist` 分支；保持 upstream/base `master` 原样。上游 Round Sync v2.5.6，保留 GPL-3.0 和原作者署名，不能在 GPL 代码上增加禁止商用的限制。

## 当前版本
- [v1.0.0-beta.4](https://github.com/l610128078/RoundList/releases/tag/v1.0.0-beta.4)，源码 `aac1bc32df61a70687184bfe7c8e9ee713c03a65`。
- Android ID `org.roundlist.openlist`，versionName 2.5.6-openlist.4，ARM64 code447、Universal code440；同一签名升级，不覆盖原版 Round Sync。
- ARM64 SHA256 `868d27e35f36649788eb9321a0d6ab16548f05dd0afa6ff3074f7212285e5090`；Universal SHA256 `0a524af978ce8ae49b8e3a4dc9b4896adc27923f9322c342d32cde218b67f3c3`。独立证书 SHA256 `1619408dc7cc8021ca4a8519934da1df707a496c116585958a0904e5e800d26f`。
- 私有签名备份名 RoundList-Signing-PRIVATE.p12、RoundList-Signing-Recovery-PRIVATE.txt，alias roundlist。不要提交密钥、口令或服务账号，发布前核对证书。
- 首选 JDK21、Gradle wrapper 8.12.1、Android SDK/Build Tools 35。按 [OPENLIST-README.md](OPENLIST-README.md) 构建；可用上游 v2.5.6 的核验原生 librclone.so，`./gradlew :app:assembleOssRelease -PusePrebuiltRclone`。依赖和 GPL 源码必须保留。
- beta.4 已通过完整构建（86任务、lint/R8、签名核对）；Android 真机 Keystore、系统分享、网络环境未代替用户测试。

## 功能和关键约定
OpenList 独立直连页面支持登录、OTP、目录、上传、改名、保留两份、跳过、明确确认覆盖、上传结果及文件分享；Android 系统分享入口支持单/多文件与 URI 权限处理，未确认目标不自行上传。
HTTPS 下 Android Keystore AES-GCM 加密登录哈希，绑定当前服务器地址和账号，无明文密码/OTP/token持久化，不参与备份。退出或清除凭据删除密钥；HTTP 不记密码，认证错误至多自动重试一次。
普通 403 与 `file exists` 有明确区分；不把其他权限错误当重名或强制覆盖。文件选择/取消必须保留可重试内容；不虚报分享成功。

## 待验证与下次维护
优先在真实 Android/HyperOS 实测 HTTPS 自动登录、OTP、重名覆盖二次确认、权限过期、断网重试及实际链接；后台任务/断点续传、目录密码目前未支持。先拉取当前维护分支核对上游变化，保持 GPL、兼容 rclone、完整 CI 后再独立签名、发布测试版，验证公开附件。在每次有实质变更或发布后更新本交接。

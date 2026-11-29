# GitHub 发布配置

仓库工作流位于 `.github/workflows/android.yml`。

- Pull Request、分支推送和手动运行会运行两种变体的单元测试并构建普通 Debug APK；不会发布调试包。
- 推送 `v` 开头且与 `app/build.gradle.kts` 中 `versionName` 一致的标签时，工作流会验证后构建并发布两个签名 APK。
- Fork 的 PR 可运行测试和普通 Debug 构建，但不会取得原仓库的 Actions Secrets；Fork 推送发布标签时，由于缺少原仓库 Secrets，签名发布任务会失败。

## 配置 Actions Secrets

在 GitHub 仓库 **Settings → Secrets and variables → Actions** 添加：

| Secret | 内容 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Release Android 签名密钥库的 Base64 文本 |
| `ANDROID_STORE_PASSWORD` | 密钥库密码 |
| `ANDROID_KEY_ALIAS` | 签名别名 |
| `ANDROID_KEY_PASSWORD` | 签名密钥密码 |
| `MFI_CERTIFICATE_BASE64` | `certificate.p7b` 文件的 Base64 内容 |
| `MFI_PRIVATE_KEY_BASE64` | `identity.pk8` 文件的 Base64 内容 |
| `MFI_CERTIFICATE_SHA256` | 证书文件的 SHA-256 校验值 |
| `MFI_PRIVATE_KEY_SHA256` | 私钥文件的 SHA-256 校验值 |
| `TIANDITU_TOKEN` | 天地图 Web 服务 Token |

Secrets 不会写入工作流源码；文件在构建期间解码，经 SHA-256 校验后只用于 Bundle APK 构建，并在工作流结束前清理。普通 APK 会检查为不含身份文件，Bundle APK 会检查为包含两份文件。发布 APK 时不要把身份文件或签名密钥库作为单独附件上传。

Fork 不会继承上游仓库的 Actions Secrets。源码只保留天地图 Token 占位符；Release 构建时从 Secret 注入 Token，但 APK 中仍可读取，应在天地图控制台设置适当的使用范围。Bundle APK 内置的身份私钥也可从 APK 中提取，生成和分发 Bundle APK 就意味着把该身份交给 APK 使用者；不要把它当作可保密的客户端凭据。

### 生成 Secret 所需的值

在自己可信的电脑上运行，不要把输出粘贴到源码或公开日志：

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('.release-signing/iap2loc-release.jks'))
Get-FileHash app/src/main/assets/identity/certificate.p7b -Algorithm SHA256
Get-FileHash app/src/main/assets/identity/identity.pk8 -Algorithm SHA256
```

把 Base64 内容设置为 `ANDROID_KEYSTORE_BASE64`；也可用同样方法读取 `certificate.p7b` 和 `identity.pk8`，将内容分别设置为 `MFI_CERTIFICATE_BASE64` 与 `MFI_PRIVATE_KEY_BASE64`。文件摘要设置为对应的 `MFI_*_SHA256`。请使用已有的发布签名密钥，不要在公开仓库重新生成或提交。

## 发布版本

先更新 `app/build.gradle.kts` 的 `versionName` 和递增 `versionCode`，提交到默认分支并等待检查通过。然后创建匹配的标签，例如 `versionName` 为 `1.0.6` 时：

```powershell
git tag v1.0.6
git push origin v1.0.6
```

工作流会自动创建 GitHub Release 并附上两个 APK 和 `SHA256SUMS.txt`。普通版和 Bundle 版使用同一个应用 ID 与签名，不能并行安装。

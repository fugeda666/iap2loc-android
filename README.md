# IAP2 Loc

通过蓝牙将 Android 手机连接到 iPhone，并发送模拟位置。定位点可在地图上选择，也可以输入经纬度；支持沿自定义路线移动位置。

## 使用

1. 从 [Releases](https://github.com/fugeda666/iap2loc-android/releases) 下载并安装一个 APK。两个版本不能同时安装。
2. 打开 Android 蓝牙，在系统蓝牙设置中与 iPhone 配对。
3. 打开 IAP2 Loc，允许蓝牙权限；需要使用手机当前位置时，也允许定位权限。
4. 点击应用顶部的蓝牙按钮，选择已配对的 iPhone。
5. 等待连接状态显示认证及定位订阅完成；可点击虫子图标查看调试日志。
6. 选择下面的点位模拟或路线模拟，并按对应步骤设置位置。
7. 点击底部“发送位置”开始发送；需要停止时点击“暂停发送”。

### 点位模拟

1. 选择“点位模拟”。
2. 在地图上点击目标位置，或打开坐标输入填写经纬度。
3. 点击“发送位置”开始发送；点击“暂停发送”停止。

### 路线模拟

1. 选择“路线模拟”。
2. 依次点击地图添加至少两个路线点；绘制时可以拖动和缩放地图。
3. 点击地图右侧的路线图标完成绘制。
4. 打开路线信息设置速度（单位 m/s）；需要时可以收藏路线。
5. 点击底部“发送位置”开始沿路线移动；点击“暂停发送”停止。

## 定位建议

若 iPhone 仍显示真实位置或模拟位置未生效，可尝试关闭 Wi-Fi、使用移动数据。也可以在代理工具中添加以下域名的 Reject 规则，避免高权重定位结果覆盖模拟位置：

```text
gs-loc.apple.com
gs-loc-cn.apple.com
```

不同设备和系统环境下的定位表现可能不同。

## GitHub Actions 配置

自动发布需要在仓库 **Settings → Secrets and variables → Actions** 添加以下 Secrets：

| Secret | 用途 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Android 发布签名密钥库的 Base64 内容 |
| `ANDROID_STORE_PASSWORD` | 密钥库密码 |
| `ANDROID_KEY_ALIAS` | 签名别名 |
| `ANDROID_KEY_PASSWORD` | 签名密码 |
| `MFI_CERTIFICATE_BASE64` | `certificate.p7b` 文件的 Base64 内容 |
| `MFI_PRIVATE_KEY_BASE64` | `identity.pk8` 文件的 Base64 内容 |
| `MFI_CERTIFICATE_SHA256` | 证书文件的 SHA-256 校验值 |
| `MFI_PRIVATE_KEY_SHA256` | 私钥文件的 SHA-256 校验值 |
| `TIANDITU_TOKEN` | 天地图 Web 服务 Token |

推送与应用版本号一致的 `v` 标签会触发签名 APK 构建并创建 GitHub Release。身份文件由 Actions Secrets 注入，不进入源码；Bundle APK 内的私钥仍可被提取。

## 致谢

感谢 [D1ngtalk/iap2loc](https://github.com/D1ngtalk/iap2loc) 原作者及贡献者对 iAP2 定位功能的探索与分享，也感谢 [LINUX DO 社区](https://linux.do/) 的交流与支持。

# 构建与验证

Windows 构建需要 JDK 17、Python 3.11+、Android SDK Platform 35、Android Build Tools 35.0.1，以及 Maven Central 的两项依赖。

- `com.sun.mail:android-mail:1.6.7`
- `com.sun.mail:android-activation:1.6.7`

在工程根目录运行下面的 PowerShell 命令，将示例路径换为本机 SDK 和下载的 JAR 路径。

```powershell
.\scripts\build-android.ps1 -Jdk 'C:\tools\jdk-17' -BuildTools 'C:\Android\Sdk\build-tools\35.0.1' -AndroidJar 'C:\Android\Sdk\platforms\android-35\android.jar' -MailJar 'C:\deps\android-mail-1.6.7.jar' -ActivationJar 'C:\deps\android-activation-1.6.7.jar'
```

默认输出 `artifacts/KindleShelf.apk`，脚本会验证 APK 签名。首次本地构建会生成独立的开发签名。若要覆盖已安装的版本，APK 必须使用同一签名密钥。指定已有密钥时，使用 `-SigningKey`、`-SigningAlias` 和环境变量 `KINDLE_SIGNING_PASSWORD`。如果密钥密码与密钥库密码不同，再设置 `KINDLE_SIGNING_KEY_PASSWORD`。

## 测试

- `python tests/backend/smoke.py` 实测两个书源的搜索、封面、简介和 EPUB，并将附件交给模拟 SMTP。需要网络访问书源。
- `scripts/test-android.ps1` 使用同样的 JDK、Android 平台 JAR 和邮件依赖，验证 EPUB、PDF、伪装成电子书的 HTML 和 TLS SMTP 附件。测试 SMTP 在本机 465 端口启动。
- `node tests/catalog/zlibrary-results.cjs` 校验 Z-Library 新旧书目链接的提取和站点校验。
- 安卓真机联调方法见 [后台配置](relay.md)。

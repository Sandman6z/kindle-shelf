# 后台服务

新版 APK 的后台直下书源是 Standard Ebooks 和 Project Gutenberg。Standard Ebooks 使用公开网页目录和 EPUB 下载入口。Project Gutenberg 使用 Internet Archive 的 Gutenberg 馆藏索引查书，EPUB 从 Gutenberg 的 PGLAF 镜像下载。App 同时使用手机查询 Z-Library 的公开书目，下载由手机浏览器在站点会话中处理。

搜索结果按书源和版本保留独立编号。封面和详情来自版本所属的书源，不可用时结果仍可显示。发件按用户选择的书源和编号获取 EPUB。

## 本机联调

从工程根目录运行 python backend/relay.py，再执行 `adb reverse tcp:8765 tcp:8765`。这条 ADB 规则让手机上的 `http://localhost:8765` 到达电脑后台。启动 App 即可搜索。USB 断开或手机重启后，重新连接并设置端口转发即可。服务器只监听电脑回环地址。Windows 也可从工程根目录运行 .\scripts\connect-android.ps1，一次启动后台并恢复 USB 转发。

用户选中结果后，App 只询问并保存 Kindle 邮箱。发件账号由服务运营者配置。运营者应确认后台发件地址已进入目标 Kindle 账号的个人文档发件许可名单。已许可时，无需在 App 重复配置。

## 后台邮件配置

启动服务前，服务运营者设置如下环境变量。

| 变量 | 作用 |
| --- | --- |
| `BOOK_SMTP_HOST` | 支持隐式 TLS 的 SMTP 服务器 |
| `BOOK_SMTP_FROM` | 固定发件邮箱 |
| `BOOK_SMTP_PASSWORD` | SMTP 授权码 |
| `BOOK_SMTP_USER` | 可选，默认使用发件邮箱 |
| `BOOK_SMTP_PORT` | 可选，默认为 465 |
| `BOOK_KINDLE_TO` | 建议用于个人部署，限制发往指定 Kindle 地址 |
| `BOOK_RELAY_KEY` | 可选访问密钥。向其他设备开放时须设置 |

本机试用可只启用搜索，健康接口 `/health` 会返回 `mailReady: false`。邮件配置完整后服务才接受发送请求。成功表示 SMTP 服务接收邮件，最终投递以 Kindle 图书馆为准。

需要脱离 USB 时，由运营者在回环服务前配置 HTTPS 反向代理和访问密钥，并在 App「维护 → 后台服务」预设 HTTPS 地址和访问密钥。请限制反向代理的请求频率。SMTP 授权码只在后台保存。

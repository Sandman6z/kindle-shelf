# Kindle Shelf · Kindle 书架

Android 电子书聚合搜索和 Kindle 邮件发送工具。首个正式版为 **v1.0.0**，支持 Android 8.0 及以上。

## 使用

1. 在首页输入书名或作者。搜索结果显示书源、作者和格式，原站提供时也会显示封面。
2. 点结果右侧的「发送」，下载并校验所选 EPUB，再通过邮件提交。首次发送需填写 Kindle 邮箱。点卡片可查看详情。
3. 有 EPUB 下载链接的 Z-Library 版本也可点「发送」，App 在后台完成原站下载。只提供原站入口的版本显示「原站 ↗」。

App 会优先复用「维护 → 本地文件发件」里的发件设置。若手机未配置发件，则使用后台 SMTP。实际使用的发件地址须加入亚马逊个人文档发件许可名单。

Z-Library 查询和本机发件可以直接在手机完成。Standard Ebooks、Project Gutenberg 和后台代发需要连接书源后台。三家书源的可用性取决于原站。如果在发送中强制关闭 App，重新发送前先检查 Kindle 图书馆。

## 工程目录

| 路径 | 内容 |
| --- | --- |
| `android/app/src/main/` | Android Manifest、Java 源码、资源和网页结果提取脚本 |
| `backend/relay.py` | 书源聚合、封面、详情、EPUB 下载和 SMTP 服务 |
| `scripts/` | Windows 构建与 Android USB 联调脚本 |
| `tests/` | Android 文件与邮件测试、后台书源与附件测试 |
| `docs/` | 构建、部署及版本记录 |

- [构建和验证](docs/build.md)
- [后台配置和 USB 联调](docs/relay.md)
- [版本记录](docs/changelog.md)

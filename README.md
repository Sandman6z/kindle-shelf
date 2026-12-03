# Kindle Shelf · Kindle 书架

Android 电子书聚合搜索和 Kindle 邮件发送工具。首个 GitHub 版本为 **v0.10.0**，支持 Android 8.0 及以上。

## 使用

1. 在首页输入书名或作者。搜索结果显示书源、作者和格式，原站提供时也会显示封面。
2. 选择 Standard Ebooks 或 Project Gutenberg 的版本，确认 Kindle 邮箱并发送。后台获取该版本的 EPUB，校验后通过邮件提交。
3. Z-Library 的书目也会出现在聚合结果中。点开书目后由手机浏览器完成下载，下载列表里的「分享 → 传书到 Kindle」可把文件交给 App。

后台 SMTP 需要先配置，发件地址须加入亚马逊个人文档发件许可名单。SMTP 接收邮件后，可在联网的 Kindle 图书馆确认收书。后台未配置真实发件账号时可以试用搜索。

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

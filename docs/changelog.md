# 版本记录

## v1.0.0

首个正式版。结果卡右侧可直接下载所选 EPUB 并发送到 Kindle，支持本机 SMTP 和后台代发。

- 保留 Standard Ebooks、Project Gutenberg 和 Z-Library 聚合搜索。提供直接 EPUB 下载的 Z-Library 条目可在 App 内发送。
- 导入文件和搜索结果共用发送状态，避免同一时间从两处提交。
- 手机和后台校验 EPUB 格式标记和容器。SMTP 接受邮件后，断开连接的错误不会把已接收的邮件标成失败。
- APK 沿用预发行版签名，覆盖安装可保留本机设置。

## v0.10.0

首个 GitHub 版本。包含 Android 客户端、Python 后台和 Windows 构建脚本。

- 一个搜索框聚合 Z-Library、Standard Ebooks 和 Project Gutenberg，支持按书源筛选。
- 实测在 Redmi K50 的聚合界面找到余华《我胆小如鼠》的 EPUB 条目。Z-Library 通过原站浏览器会话下载。
- Standard Ebooks 和 Project Gutenberg 通过后台获取 EPUB。两个书源的下载和附件生成均已测试。部署真实 SMTP 后才能核验亚马逊实际投递。

# 版本记录

## v0.10.0

首个 GitHub 版本。包含 Android 客户端、Python 后台和 Windows 构建脚本。

- 一个搜索框聚合 Z-Library、Standard Ebooks 和 Project Gutenberg，支持按书源筛选。
- 实测在 Redmi K50 的聚合界面找到余华《我胆小如鼠》的 EPUB 条目。Z-Library 通过原站浏览器会话下载。
- Standard Ebooks 和 Project Gutenberg 通过后台获取 EPUB。两个书源的下载和附件生成均已测试。部署真实 SMTP 后才能核验亚马逊实际投递。

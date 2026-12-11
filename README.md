# Research Radar 科研雷达

一个 Android 应用，用来追踪 ICLR、ICML、NeurIPS、CVPR 等会议在 OpenReview 上的论文：投稿、审稿分数和录用结果，按与你研究方向的相关性排序，并在出现高价值论文时发通知。

An Android app that tracks papers from ICLR, ICML, NeurIPS, CVPR and other venues on OpenReview (submissions, review ratings and decisions), ranks them by relevance to your research interests, and notifies you about high-value papers. The interface is available in Chinese and English.

## 截图

<p>
  <img src="docs/screenshots/list.png" width="260" alt="按相关性排序的论文列表" />
  <img src="docs/screenshots/detail.png" width="260" alt="论文详情：审稿分数、关键词和摘要" />
  <img src="docs/screenshots/settings.png" width="260" alt="设置：存储空间和同步日志" />
</p>

从左到右：按相关性排序的论文列表；论文详情，含审稿分数、命中的关键词和摘要；设置页的存储空间和同步日志。

## 功能

- **论文追踪**：同步所选会议的论文列表、审稿分数和录用状态（Oral、Poster、审稿中、被拒、已撤稿）。
- **相关性排序**：按你填写的关键词在本地打分，标题命中权重最高，其次是关键词和摘要。不调用任何大模型，不收费。
- **评分换算**：各会议打分量表不同，均分按量表换算成百分比后再比较。量表可以手动填写，留空则按已抓到的分数推断。
- **通知**：相关度和评分都达标或已录用的论文，在同步时发通知。
- **其他**：收藏、搜索、按会议和状态筛选、中英文界面、清除缓存、一键打开自己的 OpenReview 和 Google Scholar 主页。

## 各会议能看到什么

取决于会议在 OpenReview 上公开了什么：

| 会议 | 可获取的内容 |
|---|---|
| 投稿公开的会议（如 ICLR） | 全部投稿、审稿分数、录用结果 |
| 投稿不公开的会议（如 NeurIPS、ICML、CVPR） | 仅录用论文；审稿分数取决于会议是否公开 |

追踪哪些会议可以在设置里修改，每行填一个 OpenReview 会议编号，例如 `ICLR.cc/2027/Conference`。

## 账号与隐私

OpenReview 不再允许匿名读取论文数据，所以需要用你自己的 OpenReview 账号登录。

- 密码和登录令牌用 Android Keystore 加密后保存在本机。
- 应用只与 `openreview.net` 通信，没有任何自建服务器，也不收集任何数据。
- 论文数据保存在本机数据库里，可以在设置里清除。

## 构建

需要 Android Studio（或 JDK 17 以上加 Android SDK）。

```
git clone https://github.com/sunway677/Research-Radar.git
cd Research-Radar
./gradlew assembleDebug
```

生成的安装包在 `app/build/outputs/apk/debug/app-debug.apk`。也可以直接用 Android Studio 打开项目后点运行。

- 最低支持 Android 8.0（API 26）。
- 运行单元测试：`./gradlew testDebugUnitTest`

## 使用

1. 在"设置"里登录 OpenReview 账号。
2. 填写研究兴趣，每行一个英文关键词或短语，末尾加 `*2` 可提高权重。
3. 点"立即同步"。首次同步全部投稿需要几分钟。
4. 回到"雷达"页查看按相关性排序的论文。

## 代码结构

| 目录 | 内容 |
|---|---|
| `data/` | OpenReview 客户端、响应解析、关键词打分、本地数据库、设置 |
| `sync/` | 同步流程、通知、可选的后台定时同步 |
| `ui/` | Compose 界面和视图模型 |

## 说明

- 本项目与 OpenReview 及各会议没有任何关联。请合理使用，不要频繁同步，遵守 OpenReview 的使用条款。
- 请求之间有间隔，遇到限流会自动等待；遇到人机验证时会停止而不是尝试绕过。
- 相关性是简单的关键词匹配，不理解语义，结果仅供筛选参考。

## 许可证

[MIT](LICENSE)

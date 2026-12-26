# 织界（Story Weaver）— 原生安卓重构版

基于 **Kotlin + Jetpack Compose + Room V3 + OkHttp SSE + Android Keystore** 的自主剧情演化小说世界模拟器。

## 项目结构

```
app/src/main/java/com/storyweaver/app/
├── MainActivity.kt          # 应用入口、主题注入与悬浮胶囊导航（剧情 / 世界 / 好友 / 我）
├── data/
│   ├── Store.kt             # Room V3 数据库（含 V1->V2->V3 无损迁移、FriendMessage、UsageRecord）
│   ├── Branch.kt            # 分支路径回溯与私聊时间线严格隔离
│   └── Config.kt            # 多服务商配置（Android Keystore AES/GCM 加密 + 旧版自动迁移）
├── network/
│   └── Api.kt               # 多服务商 OpenAI 兼容请求、SSE 流式输出、中文报错与 Token 用量记录
├── world/
│   └── Import.kt            # Suzu v3 世界包导入、原著章节索引与本地自定义图片保存
└── ui/
    ├── Icons.kt             # 内置轻量线性矢量图标（零额外依赖）
    ├── Theme.kt             # 三套主视觉主题（苹果极简 / 轻小说 / 沉浸电影）、混排着色与背景渲染
    ├── StoryScreen.kt       # 主线剧情界面（独立气泡、一键重生成、折叠目录、导演控制台、主动消息横幅）
    ├── FriendsScreen.kt     # 分支隔离好友私聊、角色卡、自定义头像与 NPC 主动消息引擎
    ├── WorldsScreen.kt      # 世界列表、Suzu v3 导入、新建原创世界、世界专属背景与级联删除
    └── ProfileScreen.kt     # 个人中心（多服务商、按任务分配模型、外观与排版、主动消息设置、用量统计）
```

## 使用 GitHub Actions 编译 APK

1. 将解压后的全部文件覆盖提交到你的 GitHub 仓库 `main` 分支（注意删掉旧根目录下的平铺 `Api.kt`、`Branch.kt`、`Import.kt`、`Store.kt`，避免类名冲突）。
2. GitHub Actions（`.github/workflows/android.yml`）会自动触发编译并生成 `story-weaver-debug` APK 产物。

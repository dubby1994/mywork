# MyWork AI Agent

一个用 Java 开发的桌面工作行为记录 Agent。**单进程持续运行**：每 10 分钟自动截取屏幕，调用视觉大模型分析你正在做什么，识别待办事项，并实时更新一份 Markdown 工作记录文件；跨天时自动切换为新一天的文件，并为前一天生成 AI 终稿收尾。

## 功能

- ⏱️ 每 10 分钟（可配置）自动截图 + AI 视觉分析当前工作内容
- 📝 **持续更新**当天的 Markdown 工作记录文件，包含：
  1. 活动时间线 —— 按上午/下午/晚上分组，每次截图后实时重建
  2. AI 工作总结 —— 每小时（可配置）刷新一次叙述性归纳
  3. 待办事项 —— 当天识别 + 历史未完成
- 📅 **跨天自动切换**：新一天创建新 MD 文件，前一天生成 AI 终稿收尾
- 🧠 识别工作类别（编程/会议/文档/邮件/浏览…）、应用、详情
- ✅ 自动从截图中提取待办事项，去重入库
- 💾 数据持久化到 SQLite，截图按日期归档
- 🖥️ 纯命令行，单进程，跨平台（Windows / macOS / Linux）

## 技术栈

- Java 21
- `java.awt.Robot` 截屏
- OpenAI 兼容 Chat Completions + Vision 接口（默认通义千问 qwen-vl-max）
- SQLite（sqlite-jdbc）持久化
- Jackson 解析 JSON
- Logback 日志
- Maven 打包

## 环境要求

- JDK 21+
- Maven 3.8+
- 一个支持视觉的 LLM API Key（推荐国内用阿里云通义千问，免费额度多）

> ⚠️ 截图依赖系统桌面。**Windows 用户请直接在 Windows 上运行**（不要在无图形界面的 WSL/Linux 服务器里运行 agent 模式，否则 Robot 抓不到桌面）。

## 快速开始

### 1. 配置 API Key

编辑 `src/main/resources/config.properties`，填入你的 API Key：

```properties
# 通义千问（推荐，国内访问快）
ai.api.key=sk-xxxxxxxxxxxxxxxx
ai.base.url=https://dashscope.aliyuncs.com/compatible-mode/v1
ai.model=qwen-vl-max

# 或 OpenAI gpt-4o
# ai.api.key=sk-xxx
# ai.base.url=https://api.openai.com/v1
# ai.model=gpt-4o

# 或 智谱 GLM-4V
# ai.api.key=xxx.xxx
# ai.base.url=https://open.bigmodel.cn/api/paas/v4
# ai.model=glm-4v
```

通义千问 API Key 获取：登录[阿里云百炼控制台](https://bailian.console.aliyun.com/) → API-KEY 管理。

### 2. 编译打包

```bash
mvn clean package
```

生成的可运行 jar：`target/mywork-agent.jar`

### 2.1 打包为 Windows .exe（免安装 Java 运行）

在 **Windows**（PowerShell/cmd，需 Windows 版 JDK 21）下执行 `mvn clean package`，会自动额外生成一个独立 app 文件夹：

```
target/native/MyWorkAgent/
├── MyWorkAgent.exe          # 双击即可运行，无需电脑安装 Java
├── app/                     # 内含 mywork-agent.jar
└── runtime/                 # 内嵌精简 JRE（约 57M，含 AWT/JDBC/HttpClient/TLS）
```

整个文件夹约 73M，复制到任意 Windows 机器双击 `MyWorkAgent.exe` 即可运行。该步骤由 `windows-exe` profile 自动激活（按操作系统判断），仅 Windows 触发；在 WSL/Linux 下 `mvn package` 只打 jar，不生成原生包。

命令行用法与 jar 一致：

```powershell
.\target\native\MyWorkAgent\MyWorkAgent.exe summary today
.\target\native\MyWorkAgent\MyWorkAgent.exe todos
```

> 配置覆盖同理：在 exe 同级放 `config.properties`，或用系统属性 `--` 传参（jpackage 的 launcher 支持 `-D` 选项）。若想自定义 exe 图标，在 pom 的 jpackage 配置加 `--icon <图标.ico>`。
> jlink 裁剪的模块表见 pom.xml 的 `--add-modules`；如运行时报模块缺失，按需追加。

### 3. 运行

```bash
# 持续运行（每2分钟截图分析，每天20:00生成昨日总结）
java -jar target/mywork-agent.jar

# 只生成昨天的工作总结
java -jar target/mywork-agent.jar summary

# 生成今天的工作总结
java -jar target/mywork-agent.jar summary today

# 生成指定日期的总结
java -jar target/mywork-agent.jar summary 2026-07-08
```

> 打包后若想修改配置而不用重新打包，可在 jar 同目录放一个 `config.properties`，并用 `-D` 参数指向，或直接覆盖 classpath：把 `config.properties` 放到 jar 同级目录运行时优先级由 Config 决定（系统属性 > 环境变量 > classpath）。最简单方式：用 `-DaI.api.key=xxx` 之类系统属性覆盖，或解压 jar 改完再打回去。

更推荐的做法是直接用系统属性覆盖关键配置：

```bash
java -Dai.api.key=sk-xxxx -jar target/mywork-agent.jar
```

## 命令一览

| 命令 | 说明 |
|------|------|
| `agent`（默认） | 持续运行：截图分析 + 定时总结 |
| `summary [date]` | 生成工作总结，date 可为 `2026-07-08` / `today` / `yesterday`，默认昨天 |
| `todos` | 查看所有未完成待办 |
| `done <id>` | 标记某条待办为完成（id 来自 `todos` 命令） |
| `test-shot` | 仅测试截图功能 |
| `test-ai` | 截一张图并用 AI 分析一次（验证 API 配置） |
| `help` | 帮助 |

## 数据目录结构

```
data/
├── mywork.db                      # SQLite 数据库（活动记录 + 待办）
├── screenshots/
│   └── 2026-07-09/
│       ├── 09-05-00.jpg           # 按日期归档的截图
│       └── 09-07-00.jpg
└── summaries/
    └── 2026-07-09.md              # 每日工作总结（Markdown）
logs/
└── agent.log                      # 运行日志
```

## 配置项说明（config.properties）

| 配置项 | 默认值 | 说明 |
|--------|--------|------|
| `ai.api.key` | 空 | 云服务需填；本地 Ollama 留空 |
| `ai.base.url` | http://localhost:11434/v1 | OpenAI 兼容接口地址（Ollama） |
| `ai.model` | gemma3:27b | 视觉模型名 |
| `ai.timeout.seconds` | 180 | 单次调用超时 |
| `screenshot.interval.seconds` | 600 | 截图间隔（秒），600 = 10 分钟 |
| `screenshot.scale` | 0.85 | 截图缩放比例 |
| `screenshot.format` | jpg | 截图格式 jpg/png |
| `storage.dir` | ./data | 数据目录 |
| `summary.ai.refresh.interval` | 6 | AI 叙述总结刷新频率（每 N 次截图；0=从不） |
| `debug.print.analysis` | true | 控制台打印每次分析结果 |

## 工作原理

**单进程持续运行**，每 10 分钟一个循环：

1. **截图分析**：`AgentScheduler` 用 `Robot.createScreenCapture` 截图 → 缩放保存 → Base64 编码 → 发给视觉模型（Ollama gemma3:27b），返回结构化 JSON（活动/类别/应用/详情/待办）→ 存入 `activity` 表，待办去重后存入 `todo` 表。
2. **更新 MD**：每次截图后，从数据库重建当天的 `data/summaries/YYYY-MM-DD.md`：
   - 活动时间线（无需 AI，即时更新）
   - 待办清单（无需 AI，即时更新）
   - AI 叙述总结（每 6 次截图 ≈ 每小时刷新一次，其余复用缓存，避免每 10 分钟都调 AI）
3. **跨天收尾**：检测到日期变化时，为新一天创建新 MD，并为前一天调用 AI 生成完整终稿。

## 数据目录结构

```
data/
├── mywork.db                      # SQLite 数据库（活动记录 + 待办）
├── screenshots/
│   └── 2026-07-09/
│       ├── 09-05-00.jpg           # 按日期归档的截图
│       └── 09-15-00.jpg
└── summaries/
    ├── 2026-07-09.md              # 当天工作记录（持续更新，跨天后变终稿）
    └── 2026-07-10.md              # 新一天的记录
logs/
└── agent.log                      # 运行日志
```

## 注意事项

- 截图会经过缩放（默认 0.85）以平衡清晰度与速度，如需更高识别精度可调高 `screenshot.scale`。
- AI 叙述总结默认每 6 次截图（≈1 小时）刷新一次，避免每 10 分钟都跑一次 27B 模型；活动时间线和待办每次都即时更新。设 `summary.ai.refresh.interval=1` 可改为每次都刷新。
- 所有数据都存在本地，不上传任何第三方（除你配置的 LLM 服务商用于分析）。

## 项目结构

```
src/main/java/com/mywork/agent/
├── Main.java                      # 入口，CLI 命令分发
├── config/Config.java             # 配置加载
├── screenshot/ScreenshotService.java  # 截图
├── ai/
│   ├── AIService.java             # AI 接口
│   ├── AnalysisResult.java        # 分析结果模型
│   └── OpenAICompatibleVisionService.java  # OpenAI 兼容实现
├── storage/
│   ├── DatabaseManager.java       # SQLite 连接/建表
│   ├── ActivityRepository.java    # 活动记录 CRUD
│   ├── TodoRepository.java        # 待办 CRUD
│   └── model/{ActivityRecord,TodoItem}.java
├── summary/SummaryService.java    # 每日总结生成
└── scheduler/AgentScheduler.java  # 调度核心
```

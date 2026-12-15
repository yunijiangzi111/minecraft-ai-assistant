# 更新日志

## 仓库维护 · 2026-12-15

增加中英文下载与测试说明。Windows 核心测试可独立运行，覆盖 PR 和 main 分支推送。游戏代码、版本号及已发布的 0.7.1 JAR 保持不变。

## [0.7.1](https://github.com/yunijiangzi111/minecraft-ai-assistant/compare/v0.7.0...v0.7.1) · 2026-12-14

- 新增 `/ai local` 和 `/ds local`。主手和配方只查本机，关闭本次搜索，不会转模型。私密结果分行显示，公开聊天保留原有分块。
- `/ai cancel` 取消排队任务、尝试中断请求、阻止后续总结和迟到回复。状态只计已启动的请求。时间、天气预设会在预览与提交前核对命令权限。
- 加强配置字段、凭据文本和搜索来源链接检查。模型和搜索按字节限制成功响应，正文停顿也有超时。搜索设置补充单独计费提示。
- 构建时检查发行包。增加回环 HTTP、取消、服务商切换及权限回归。实际联网服务仍需按服务商验证。

## [0.7.0](https://github.com/yunijiangzi111/minecraft-ai-assistant/compare/v0.6.0...v0.7.0) · 2026-12-13

- 本地查询、操作预览、确认和取消、搜索、诊断及内置 ChatCmd 提示跟随游戏语言。中文环境使用中文，其余环境使用英文。
- 增加英文主手、配方、时间天气、物品、状态效果、要塞和等级请求，支持 `/ai run /…` 和 `/ai execute /…`。保留中文指令及 `/ds`。
- 扩展 ChatCmd 的英文结构名、效果、重置、确认与取消指令。批量清除和重置目标按精确名称匹配。游戏语言变化时刷新物品名称索引。
- [中文示例](README.md) · [English examples](README.en.md)

## [0.6.0](https://github.com/yunijiangzi111/minecraft-ai-assistant/compare/v0.5.0...v0.6.0) · 2026-12-13

- 新增小米 MiMo、MiniMax、豆包、智谱 GLM、OpenAI GPT、Google Gemini、Anthropic Claude 和 Mistral AI。MiniMax 中国站和国际站分别绑定，豆包可填写方舟接入点 ID。
- F8 使用两列服务商列表。原有配置继续生效，保存后才更换模型。MiniMax 分离思考内容，Claude 使用兼容接口。
- 非中文环境提供英文设置、聊天工具栏、主要命令帮助和 [英文说明](README.en.md)。部分本地指令和提示仍为中文。
- 扩展 Google API Key 格式识别。各服务商真实 API 调用、多人和完整整合包尚未验证。

## [0.5.0](https://github.com/yunijiangzi111/minecraft-ai-assistant/compare/v0.3.3...v0.5.0) · 2026-12-13

本次汇总自 0.3.3 以来的本地更新。

### 模型和设置

- 按 F8 选择 DeepSeek、Kimi、通义千问或自定义 HTTPS Chat Completions 接口。每家都可以手动填写模型 ID。
- 新增 `/ai`，保留 `/ds` 作为同一入口的别名。两条命令都使用当前配置，输入 `/ai status` 可查看所选模型。
- API Key 按游戏实例和完整接口地址隔离。切换服务商或编辑自定义地址时清空未保存的密钥。联网搜索继续使用独立的 DeepSeek Search Key。
- 从 0.4.0 本地测试版升级时不再需要 Codex CLI，移除 `/gpt`。

### 游戏内功能

- 按产物索引已同步配方，合并同类材料。问答可引用匹配的模组版本、物品 ID 和配方摘要。
- 支持根据当前玩家可用的命令生成操作预览。命令需要玩家点击确认，旧确认按钮失效后无法重复执行。
- 增加要塞传送、等级调整和状态效果清除等操作，改进公开问答配色、回复换行和聊天历史键。

### 验证范围

- Minecraft 1.21.1、NeoForge 21.1.248、Java 21。独立客户端使用测试凭据验证了旧配置读取、模型切换、密钥隔离和本地配方查询。
- 本次未验证真实付费 API、完整整合包及多人环境。

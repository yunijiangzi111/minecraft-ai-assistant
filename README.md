# Minecraft 游戏内 AI 助手

[下载最新版本](https://github.com/yunijiangzi111/minecraft-ai-assistant/releases/latest) · [English setup guide](README.en.md) · [隐私说明](PRIVACY.md) · [自动测试](https://github.com/yunijiangzi111/minecraft-ai-assistant/actions/workflows/core.yml)

输入 `/ai local 手上是什么` 或 `/ai local 配方 工作台`，无需密钥即可在本机查看物品和已同步配方。按 **F8** 配置模型后，还可以提问、搜索和预览游戏指令。旧命令 `/ds` 与 `/ai` 共用当前模型，切换前可用 `/ai status` 查看。内置 ChatCmd 的 `#` 中英文快捷指令。

当前源码版本 **0.7.2**，支持 Minecraft **1.21.1**、NeoForge **21.1.248 至 21.2 之前**，使用 Java **21**。模组装在客户端即可。

[查看更新日志](CHANGELOG.md)

## 第一次使用

在发布页的 Assets 中下载以 .jar 结尾的文件，源码压缩包不能直接放进游戏。先试用本地查询，联网问答需要自己的 API Key，可能产生费用。请勿在聊天或 Issue 中粘贴密钥、完整配置或未脱敏日志。

## 安装

1. 关闭游戏，把 `mc-assistant-probe-0.7.2-mc1.21.1-neoforge.jar` 放进当前游戏实例的 `mods` 文件夹。构建方式见下文。
2. 从旧版升级时，移出旧的助手 JAR，只留一个版本。独立版 ChatCmd 可以同装，助手会自动停用内置的 `#` 解析。
3. 在世界中按 **F8**，点击顶部的「服务商」按钮，在两列列表中选择服务商和模型，输入自己的 API Key，点击「保存并使用」。也可以直接改模型 ID。切页只浏览配置，未保存的密钥会清空。
4. 输入 `/ai status` 查看当前服务与模型。升级后保留原有 DeepSeek 配置，不再注册 `/gpt`，不依赖本机 CLI 或订阅登录。

## 不用密钥查配方

进入世界，按 **T** 打开聊天，点 **配方**。输入物品名的一部分或注册 ID，或点 **主手**。同名物品可以对照 ID 选择。滚轮或左右按钮翻页，搜索框回车打开本页第一项的图解。关闭图解可以返回原来的搜索结果。

| 想做什么 | 可以直接输入 |
| --- | --- |
| 做 65 支火把要多少材料 | `/ai local 材料 65 火把` |
| 直接看 17 个活塞的合成图 | `/ai local 图解 17 活塞` |
| 在聊天栏看钻石镐的摆法 | `/ai local 摆法 钻石镐` |
| 看木棍的第二种工作台方案 | `/ai local 材料 12 木棍 #2` |
| 查主手物品能做什么 | `/ds local 用途 主手` |
| 按产物所属模组查看铁锭用途 | `/ai local 用途 铁锭 @*` |
| 筛选机械动力的产物 | `/ai local 用途 minecraft:iron_ingot @create` |

**图解**左边是工作台，右边是本次合成的材料总数。点格子能继续查该材料的配方，会自动带上所需数量。用左上角返回键回到上一层，最多向下查看 12 层。点材料行可轮换替代品，右键反向切换。右上角箭头切换合成方案。底部加减号每次改 1 个，按住 Shift 每次改 64 个。目标范围为 1–9999。以一次产出 4 支的火把为例，目标 65 支要合成 17 次，实际得到 68 支。

**用途**按物品的默认状态匹配已同步的配方材料，每页列出 5 种产物。点编号查配方，点「模组」查看各模组的产物数，也可在命令末尾加 `#2` 指定第 2 页。配方和物品名以当前连接及游戏语言为准。查询按产物去重，可能遗漏需要特定组件、机器状态或动态生成的配方。

材料清单只换算普通有序、无序工作台配方的投入量，不扣除库存或返还的容器，不自动合成。机器和特殊配方可用 `/ai local 配方 <物品 ID>` 查看已同步的信息。图解、材料和用途指令请保留 `local`，省略后可能进入普通问答或联网搜索。

## 只查本机，还是发给朋友？

- **只查本机**用 `/ai local 配方 create:rose_quartz` 或 `/ds local 手上物品怎么合成`。即使开启「公开问答」，本次查询也只在本机显示。它会关闭下一次搜索，不会将无法识别的输入交给模型，也不会生成操作。下一条普通提问仍按原来的公开开关处理。
- **发给朋友**时，打开「公开问答」，关闭「联网搜索」，输入 `/ai 配方 工作台`。问题和答案会进入游戏普通聊天。主手物品的自定义名也可能出现在公开回答中。
- **停止等待**用 `/ai cancel`。这会撤销待确认操作、关闭搜索、取消排队中的问答和总结、尝试中断在途请求并丢弃迟到回复。不能撤回已发送的内容，服务商可能仍会计费。`/ai status` 显示本次连接已启动的调用次数，不能用作账单。

游戏本身可能将本机聊天写入日志。仅在 F8 的密钥框粘贴密钥。详见[数据流与本地存储说明](PRIVACY.md)。

## 模型和费用

| 服务商 | 可选预设 | 接口 |
| --- | --- | --- |
| DeepSeek | `deepseek-flash`、`deepseek-v4-pro` | [DeepSeek API](https://api-docs.deepseek.com/) |
| Kimi | `kimi-k2.6`、`kimi-k3`、`kimi-k3.1-pro` | [月之暗面中国站](https://platform.kimi.com/docs/api/chat) |
| 通义千问 | `qwen-flash`、`qwen-plus`、`qwen-max` | [阿里云百炼北京地域](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions/) |
| 小米 MiMo | `mimo-v2.6-flash`、`mimo-v2.6-pro` | [小米开放平台](https://mimo.mi.com/docs/en-US/api/chat/openai-api-post) |
| MiniMax | `MiniMax-M3.1-Flash`、`MiniMax-M3` | [中国站](https://platform.minimaxi.com/docs/api-reference/text-openai-api) 和 [国际站](https://platform.minimax.io/docs/api-reference/text-openai-api) 分开保存 |
| 豆包 | `doubao-seed-2-1-lite-260915`、`doubao-seed-2-1-pro-260915` | [火山方舟北京](https://docs.volcengine.com/docs/ark/text-generation?lang=zh)，也可填自己的 `ep-…` |
| 智谱 GLM | `glm-4.7-flash`、`glm-5.2` | [智谱开放平台](https://docs.bigmodel.cn/cn/guide/develop/openai/introduction) |
| OpenAI GPT | `gpt-5.4-mini`、`gpt-5.4-nano`、`gpt-5.4` | [OpenAI API](https://developers.openai.com/api/docs/models/gpt-5.4-mini) |
| Google Gemini | `gemini-3.5-flash-lite`、`gemini-3.5-flash` | [Gemini API 兼容接口](https://ai.google.dev/gemini-api/docs/openai) |
| Anthropic Claude | `claude-haiku-4-5`、`claude-sonnet-4-6` | [Anthropic 兼容接口](https://platform.claude.com/docs/en/cli-sdks-libraries/libraries/openai-sdk)，每次最多输出 1024 tokens |
| Mistral AI | `mistral-small-latest`、`mistral-large-latest` | [Mistral API](https://docs.mistral.ai/getting-started/quickstarts/studio/activate-and-generate-api-key) |
| 自定义 | 由玩家填写 | 支持 Bearer 认证和非流式 Chat Completions 的完整 HTTPS 地址，例如 `https://example.org/v1/chat/completions` |

以上 11 家服务商都需要独立的 API 凭据。GPT 使用 OpenAI API，不读取 ChatGPT 订阅或 Codex 登录。游戏语言为中文时显示中文，其他语言显示英文。语言切换后新消息和物品索引随之更新。中英文指令始终都可输入。

请按服务商控制台实际开放的模型和地域选择，百炼专属域名和其他地域请用自定义。玩家自行承担 API 费用。工具调用、一次格式纠正或不支持工具时改用普通问答都可能增加请求次数。模组不会自动切到其他服务商。

普通问答可能发送本次问题、匹配的物品与配方、模组版本、可用命令名及所选命令语法。仅本机显示也会调用所选模型。切换配置会关闭公开问答并撤销待确认提案，已发出的请求仍可能计费。联网搜索另需在「搜索」页配置 DeepSeek Search Key，启用后搜索词发往 DeepSeek，结果交由当前模型总结。

密钥按游戏实例和完整接口地址隔离。Windows 凭据管理器不可用时，密钥只在本次运行中有效。切回已绑定接口可留空沿用，删除前需在对应页确认。配置文件记录地址、模型 ID 和凭据引用。只使用可信接口，避免在地址、模型 ID 或聊天中填写密钥。分发整合包时只带模组 JAR，不要打包个人配置、日志或凭据。

## 中英文指令

在游戏语言设置里切换语言即可，无需重启。物品名、模组名和服务器回执由游戏、资源包或服务器提供。遇到同名物品或翻译缺失时，请使用完整注册 ID。公开问答通过普通聊天发送，其他玩家会看到发送方的文字。

| 中文输入 | English input | 用途 |
| --- | --- | --- |
| `/ai 手上是什么` | `/ai What am I holding?` | 主手物品、数量和耐久 |
| `/ai 手上物品怎么合成` | `/ai recipe held` | 主手物品配方 |
| `/ai 工作台怎么合成` | `/ai How do I craft a crafting table?` | 按游戏内名称查询 |
| `/ai 配方 create:cogwheel` | `/ai recipe create:cogwheel` | 按物品 ID 查询 |
| `/ai 把时间改成白天` | `/ai set time to day` | 时间预设 |
| `/ai 把天气改成晴天` | `/ai clear weather` | 天气预设 |
| `/ai 给我1把钻石剑` | `/ai give me a diamond sword` | 获取物品 |
| `/ai 只清除夜视` | `/ai clear night vision` | 清除指定的当前效果 |
| `/ai 把我传送到要塞` | `/ai teleport me to the nearest stronghold` | 单人或房主传送 |
| `/ai 执行 /time set noon` | `/ai run /time set noon` | 预览原版命令 |
| `/ai 给我加1级经验等级` | `/ai add 1 XP level` | 模型提案，需要 API |

关闭联网搜索后，以上配方和预设可离线使用。`/ai` 操作需要确认，`/ai cancel` 可以取消。内置 ChatCmd 的 `#` 快捷指令是独立入口，多数会直接提交。批量清除和重置全部等操作需二次确认，可用 `#确认` 或 `#取消`，英文为 `#confirm` 和 `#cancel`。

## 快速开始

| 你输入 | 游戏里的行为 |
| --- | --- |
| `/ai 手上是什么` | 显示主手物品、物品 ID 和数量 |
| `/ai 手上物品怎么合成` | 查当前客户端已同步的配方 |
| `/ai 钻石剑怎么合成` | 按当前游戏语言的物品名查配方，主手可以为空 |
| `/ai 配方 create:cogwheel` | 按完整物品 ID 查配方 |
| `/ai 红石比较器怎么用` | 将普通问题发给配置好的模型 |
| `/ai 把时间改成白天` | 预览本地预设，点击聊天栏的「确认执行」 |
| `/ai 给我加1级经验等级` | 预览增加原版经验等级，点击聊天栏的「确认执行」 |
| `/ai 给我加1级 L2 基础难度` | 预览增加 L2 基础等级，由游戏校验权限和处理结果 |
| `/ai 清除我身上的药水效果` | 确认后清除自己的全部状态效果。只清夜视可说「只清除夜视」 |
| `/ai 把我传送到要塞` | 房主或单人玩家点击「确认传送」后查找当前维度最近的要塞，在房间中选落点 |
| `/ai 给我1个钻石剑` | 预览物品指令，点击「确认执行」后按玩家权限提交 |
| `/ai 执行 /time set day` | 预览一条已知的服务端指令并点击确认 |
| `#给我1个钻石剑` | 用玩家自己的身份发送原版指令，由服务端判定权限 |
| `/ai status` | 查看本次连接的模型、搜索和总结请求次数 |

按 **Shift+3** 会打开聊天并填入 `#`。如果你想在聊天里原样发送一个以 `#` 开头的句子，用 `##` 开头。

例如直接问 `/ai 玫瑰石英的配方有哪些`，助手会查当前连接已同步、以玫瑰石英为产物的配方，并显示材料数量。普通问答若提到可识别的模组或物品，会按需附上加载版本、物品注册 ID；涉及制作时最多附每种物品两条配方摘要。

查本地配方时请关闭「联网搜索」。有同名物品时，助手会提示用完整 ID 指定。找不到物品或当前客户端没有同步到配方时，会在聊天栏说明。

## 用自己的话发指令

关闭「联网搜索」，直接用 `/ai` 说想做的事，例如「让火不要再蔓延」。已有的本地操作仍可直接预览。其他请求由模型根据当前服务器提供给玩家的命令名称选择一条，再读取这条命令的参数用法，生成一条完整指令。工具需要模型接口支持。

拟好的指令仅在本机显示，点击「确认执行」后才提交。游戏在生成预览和确认时都校验命令；换世界、重新提问或输入 `/ai cancel` 可使旧提案失效。需要先查询坐标等运行结果的操作仍需相应的查询能力。

## 聊天栏开关

- **公开问答**开启后，提问和回复会通过游戏普通聊天发送，同局玩家无需安装助手。玩家重生后保持当前开关，重新进入世界或连接服务器时默认关闭。模型问答会把问题发给模型服务，本地查询可以离线完成。
- 模型回答优先显示结论，后续按步骤换行。请求成功信息写入诊断日志，聊天栏保留回答和失败提示。
- 房主安装助手并开放本地世界时，朋友也能看到浅金色提问和浅蓝色回复、续行。在独立服务器上，安装助手的客户端可在本机显示这些颜色。
- 在聊天栏按 `/` 打开指令输入后，可按 `↑` 调出历史指令并回车提交。设置可用鼠标点击，或在游戏中按 F8 打开。
- **联网搜索**默认关闭。点击开启后，提交下一条 `/ai 问题` 或 `/ai search 关键词` 即使用本次授权，开关随即复位。结果与来源跟随「公开问答」设置。再次点击或输入 `/ai cancel` 可以取消尚未使用的授权。
- 搜索只向 DeepSeek Search API 发送本次关键词和结果数上限。搜索成功后，配置了模型的客户端最多会再请求一次总结。创世神的 `//set hand` 等游戏指令照常由相应模组处理。

## 在 Windows 验证核心逻辑

安装 JDK 21 和 Python 3.10+，在仓库根目录运行 `python scripts/test-core.py`。脚本从 Maven Central 下载并校验 Gson 2.10.1 和 JNA 5.14.0。离线时可把两个同名 JAR 放在一个目录，将目录路径作为脚本参数传入。

推送至 main 或发起 PR 时，GitHub Actions 运行相同测试。测试使用模拟服务、回环网络和临时 Windows 测试凭据，不需要游戏、存档或真实 API Key。测试只编译测试入口引用的代码。游戏界面、NeoForge 集成和发行包仍需单独验证。

## 从源码构建

需要 Java 21、Gradle 9.2.1 和一个已安装 Minecraft 1.21.1 / NeoForge 21.1.248 的 PCL 实例。构建脚本从该实例及其所在 `.minecraft/libraries` 目录读取编译依赖。

```powershell
gradle "-PinstanceDir=你的PCL实例目录" --offline clean build
```

构建会运行离线测试，检查 JAR 版本、入口、资源和 ChatCmd 许可，产物写入 `build/libs/`。追加 `-PfullTimeouts=true` 可在本机回环服务验证响应正文停顿后的 60 秒模型超时和 20 秒搜索超时。HTTP 成功响应上限为 1 MiB。

## 许可与致谢

助手代码保留权利。内置的 ChatCmd 0.8.2 解析代码来自芋泥酱子的 ChatCmd，适用其 MIT 许可，来源说明和许可随 JAR 一同打包。 [ChatCmd 仓库](https://github.com/yunijiangzi111/chatcmd) · [来源说明](src/main/resources/META-INF/ChatCmd-NOTICE.txt) · [MIT 许可](licenses/ChatCmd-LICENSE-MIT.txt)

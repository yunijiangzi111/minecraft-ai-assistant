# 数据流与本地存储 · 0.8.0

[English](#english)

「公开问答」控制游戏内的分享。关闭时，普通模型提问仍会发送给服务商。只想离线查询时，请用随身终端或 `/ai local`。没有匹配结果时，本地入口不会调用模型或执行操作。

| 操作 | 使用的数据 | 去向 |
| --- | --- | --- |
| 配方、用途、图解和最近方案 | 物品名、注册 ID、主手物品、客户端已同步的配方。点「发送到聊天栏」才将界面结果复制到自己的聊天栏 | 本机。即使打开公开问答，按钮也不会广播 |
| 饰品背包 | 仅检查当前本地玩家穿在 Curios 功能栏中的背包。可读容器组件、Create: Storage 物品与工具区、Sophisticated Backpacks 已有的同步副本。后者只查装备对应的 UUID，内容可能滞后 | 仅读取客户端已有数据，不向服务器请求背包，不读存档或其他玩家，不外发。未同步或损坏时显示未读 |
| 缺料、备料、能做多少、能加工多少、比方案 | 按需核对主背包、快捷栏和上述可读储物格。同一库存逐个方案独立核对。不读副手、机器、箱子和嵌套背包 | 本机。切换目标、方案、概率或手动重算时可重新核对。结果不进入模型上下文 |
| 终端位置、地图和建筑搭配 | 主动查看时读取当前维度、坐标或方块名称。地图入口尝试打开已装的 Xaero 世界地图，JEI 入口交给本机 JEI | 本机。第三方模组有各自的数据处理方式 |
| 截图图库 | 按需列出当前实例 `screenshots` 根目录内最多 128 个 PNG 文件名，读取所选截图进行预览 | 仅在本机显示，不上传、不修改截图 |
| 方案、AI 对话、推荐和临时位置 | 最多保留 24 个可重开的方案引用、32 组成功问答、12 个坐标标记。推荐页按问题关键词筛选，起草消息需按回车才会提交 | 仅本次连接的内存，断开清空。不会自动把历史、截图、坐标或背包放进提示词 |
| 普通提问与指令规划 | 本次问题、系统提示、模型 ID、手选思考档位、匹配的物品与配方、模组版本，可能包括可用命令名、选中命令语法与工具定义 | `/ai` 使用所选接口，`/ds` 仅使用 DeepSeek。规划可能请求两次，同一接口分别计费。失败后不改用备用模型 |
| 单次联网搜索 | 开启后发送本次关键词、结果数上限 5。总结请求包含关键词、标题、摘要和链接 | DeepSeek Search 使用单独的 Key。最多追加一次总结，交给本次命令对应的模型。两项服务可能分别计费 |
| 公开问答 | 手动开启后可发送普通问题、回答、搜索结果与来源、部分主手信息和操作状态。可能包含自定义物品名 | 游戏普通聊天。关闭后未分享的回复转本机，已发内容无法撤回。重连默认关闭 |
| 游戏操作 | 确认后以你的身份提交命令。内置 ChatCmd 的多数 `#` 快捷指令直接提交 | 当前游戏服务器按权限处理 |

模型和搜索密钥通过各自的 Authorization 请求头发送。仅使用可信的 HTTPS 地址。内置过滤只识别部分凭据样式和当前使用的密钥，不能识别所有个人信息。不要在聊天、网址、模型 ID 或物品名中填写秘密。模型生成的文字和网页摘要可能有误。确认操作前检查目标、范围和参数。

- 实例内的 `minecraft_ai_assistant/config/` 保存端点、模型 ID、手选思考档位和凭据引用，包含按服务商存放的历史配置。密钥按实例目录和完整端点绑定。更换目录或端点时可能需要重新绑定。
- Windows 凭据管理器不可用或写入失败时，新密钥只在当前进程可用。删除密钥时，在 F8 选中对应端点或搜索页，按两次删除确认。仅删除 JAR 或配置文件不会清除系统凭据。
- `minecraft_ai_assistant/logs/diagnostics.log` 记录时间、编号、状态类别、耗时和端点短哈希。Minecraft 自身和其他模组可能另外记录聊天内容，包括本机消息。分享日志前请检查并脱敏。
- `/ai cancel` 会停止等待，无法撤回已经送达的请求。调用次数不是计费凭证。外部服务的数据处理和留存由服务商决定。

## English

**Public controls in-game sharing.** Ordinary AI questions still go to your provider with Public off. Use the terminal or `/ai local` for offline tools. An unknown local query does not trigger search, model calls or game actions.

| Action | Data and destination |
| --- | --- |
| Recipes, uses and guides | Synced recipes, registry names, IDs and the held item stay on your client. **Send to chat** prints to your own chat even with Public on. |
| Equipped packs | The reader looks only at your functional Curios slots. It can read a container component, Create: Storage items and tools, or a previously synced Sophisticated Backpacks snapshot for the equipped UUID. Snapshots can lag. Missing or invalid data is marked unreadable and excluded. The assistant never requests a pack sync or reads save files or other players. |
| Inventory calculations | On explicit checks and recalculations it compares the inventory, hotbar and readable equipped packs with the recipe. It skips offhand, machines, nearby containers and nested storage. Counts and shortages stay local. |
| Map, position, palettes, JEI | Coordinates, dimension and block names are read locally on demand. The map and JEI buttons can open the corresponding installed mod, which has its own behavior. |
| Gallery | The client lists up to 128 PNGs in this instance's top-level `screenshots` folder and previews the selected file locally. It does not upload or modify screenshots. |
| Terminal history | Up to 24 plan references, 32 successful AI exchanges and 12 position marks stay in memory until disconnect. Suggested plans filter your questions by keyword. Drafts wait for Enter. No history, screenshots, coordinates or inventory are automatically attached to future questions. |
| AI and command planning | The selected endpoint for `/ai` or DeepSeek for `/ds` may receive the question, system prompt, model ID, chosen effort, relevant items, recipes, mod versions, command names, syntax and tool definitions. Planning can require two calls to the same endpoint. There is no paid fallback after failure. |
| One-shot search | With search enabled, DeepSeek Search receives your keywords and a limit of five results under a separate key. The model assigned to the command can receive the keywords, titles, excerpts and URLs for one summary. Both services may charge. |
| Public answers | When enabled, regular questions, answers, search results, source links, held-item information and some status messages may go to ordinary game chat, including custom item names. Turning sharing off keeps unsent replies local. Reconnecting resets the switch. |
| Actions | Confirmed commands use your player identity. Most ChatCmd shortcuts beginning with `#` submit immediately. Server permissions apply. |

Each service receives its own key in the Authorization header. Use trusted HTTPS URLs only. Filtering covers some credential patterns and active keys. Keep private data out of chat, URLs, model IDs and item names. Check generated instructions and command arguments before confirming.

The instance's `minecraft_ai_assistant/config/` folder stores endpoints, model IDs, chosen effort and credential references, including provider profiles. Keys are bound to the instance directory and full endpoint. If Windows Credential Manager is unavailable or a write fails, the new key lasts for this process only. To remove a key, select its endpoint or the search page in F8 and confirm deletion. Removing the JAR or config alone does not clear system credentials.

The assistant's `minecraft_ai_assistant/logs/diagnostics.log` records time, request ID, status category, duration and a short endpoint hash. Minecraft and other mods may log even private messages. Review logs before sharing. Cancelling cannot recall requests already delivered. Counts are not billing records. Provider policies govern retention.

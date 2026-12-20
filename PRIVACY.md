# 数据流与本地存储 · 0.7.5

[English](#english)

公开问答控制的是**游戏聊天**。普通模型问题在关闭公开问答时仍会发送给服务商。要确保这次只在本机查主手或配方，请用 `/ai local`。

| 操作 | 本次可能发送的内容 | 接收方 |
| --- | --- | --- |
| 能做多少、能加工多少、比方案及其重算、翻页和备到按钮 | 按需将快捷栏和主背包与配方比对。各方案分别核对，不保存背包快照，不读副手、装备、机器或容器。物品、数量、缺口和概率估算可能进入本地聊天日志 | 仅本机，关闭下一次搜索。不发给模型、搜索或游戏公共聊天 |
| `/ai local 配方 工作台` | 不发送问题和答案。仅使用游戏已同步的信息 | 仅本机显示，关闭下一次搜索 |
| 聊天栏「配方」、图解、材料与用途 | 在本机筛选注册名和 ID，按需读取主手物品类型与已同步配方。选中物品的 ID 和查询结果可能进入本地游戏日志 | 仅本机显示，不扫描库存，不发送模型或搜索请求 |
| 缺料按钮、缺料指令和已识别的缺料问法 | 按需检查主背包和快捷栏里可用于当前方案的数量，不读取装备、副手、箱子或嵌套存储。图解核对模式定期更新，聊天输出可能留在本机日志 | 仅本机，不公开，不发给模型或搜索 |
| 机械动力备料、无工作台配方时转入备料的缺料查询 | 主动查看、修改目标或方案、切换概率、重算时核对主背包和快捷栏。按物品类型和数量计算，流体和工具另列。不读取副手、容器、机器或装备，不持续扫描。聊天记录可能包含用量和缺口 | 仅本机，不公开，不发给模型或搜索 |
| 工序、JEI 跳转 | 读取已同步配方。点击 JEI 时把所选物品的默认状态及配方或用途选择交给本机 JEI。第三方模组另有自己的行为 | 仅本机。直接打开界面按钮不提交普通问题 |
| 关闭搜索的普通本地查询 | 开启公开问答时发送原问题、物品名、数量或配方等结果，可能包含自定义物品名 | 当前游戏普通聊天 |
| 普通模型问答和操作规划 | 模型 ID、系统提示、本次问题、匹配的物品与配方、相关模组版本。可能包括可用命令列表、选中命令的语法及工具定义 | 当前选择的模型端点。工具查询、格式纠正或兼容回退可能产生多次请求 |
| 单次联网搜索 | 本次关键词、结果数上限 5。若配置了模型，总结请求还包含关键词、结果标题、摘要和来源链接 | DeepSeek Search 使用单独的搜索 Key。总结另发给当前模型，可能分别计费 |
| 公开问答 | 问题、回复、搜索词、结果或来源、部分提案与状态。其他玩家和服务器可能留存 | 游戏普通聊天。关闭后，尚未分享的回复转本机，已发消息无法撤回 |
| 操作 | 确认后以你的身份提交命令。大部分独立的 ChatCmd `#` 快捷指令会直接提交 | 当前游戏服务器，需具备对应权限 |

模型和搜索密钥通过各自的 Authorization 请求头发送。仅使用可信的 HTTPS 地址。内置过滤只识别部分凭据样式和当前使用的密钥，不能识别所有个人信息。不要在聊天、网址、模型 ID 或物品名中填写秘密。模型生成的文字和网页摘要可能有误。确认操作前检查目标、范围和参数。

- 实例内的 `minecraft_ai_assistant/config/` 保存端点、模型 ID 和凭据引用，包含按服务商存放的历史配置。密钥按实例目录和完整端点绑定。更换目录或端点时可能需要重新绑定。
- Windows 凭据管理器不可用或写入失败时，新密钥只在当前进程可用。删除密钥时，在 F8 选中对应端点或搜索页，按两次删除确认。仅删除 JAR 或配置文件不会清除系统凭据。
- `minecraft_ai_assistant/logs/diagnostics.log` 记录时间、编号、状态类别、耗时和端点短哈希。Minecraft 自身和其他模组可能另外记录聊天内容，包括本机消息。分享日志前请检查并脱敏。
- `/ai cancel` 会停止等待，无法撤回已经送达的请求。调用次数不是计费凭证。外部服务的数据处理和留存由服务商决定。

## English

**Public controls in-game sharing.** With Public off, ordinary AI questions still go to your provider. Use `/ai local recipe crafting table` for a read-only private lookup. This consumes the search toggle without contacting search or a model.

| Action | Data and destination |
| --- | --- |
| Capacity, machinecapacity, compareplans and their recheck, paging and next-target buttons | Checks each plan against the hotbar and main inventory on demand. No stored snapshots, offhand, equipment, machines or containers. Item names, counts, deficits and estimates may enter local game logs. Disarms Search. No model, search request or public chat. |
| Recipes browser, views, plans and uses | Filters registered names and IDs locally. Can read the main-hand item type and synced recipes. No inventory scan, model request or web search. Selected IDs and results may appear in local game logs. |
| Missing materials button, command or recognized question | Checks the main inventory and hotbar for matching inputs. Excludes armor, offhand, containers and nested storage. Updates while the comparison is open. Local game logs may contain results. No public chat, model or search. |
| Create supplies, including fallback from Missing | Checks matching item types and counts in the main inventory and hotbar on request, changes of target, process or probability, and refresh. Excludes equipment, offhand, containers and machines. No background polling. Local chat logs may include totals and shortages. No public chat, model or search. |
| Processing and JEI | Uses synced recipes. Opening JEI passes the default item stack and input or output role to the local JEI runtime. Third-party mods have their own policies. |
| Other local lookup without the local-only prefix | With Search off and Public on, the game server receives the question and result, possibly including a custom item name. |
| Model chat and planning | The selected endpoint receives the model ID, instructions, question and possibly matching items, recipes, mod versions, available command names, selected syntax and tool definitions. Planning, format retries and fallback can cost extra. |
| Web search | DeepSeek Search gets the query and result limit of five with its own key. The selected model may separately receive the query, titles, snippets and source URLs for a paid summary. |
| Public chat | Players and servers can see and retain shared questions, replies, searches, sources, some proposals and status messages. Turning it off keeps unsent replies private. |
| Actions | Confirmed actions submit game commands as you. Most separate ChatCmd shortcuts starting with `#` submit immediately. Server permissions apply. |

Each service receives its own key in the Authorization header. Use trusted HTTPS URLs only. Filtering covers some credential patterns and active keys. Keep private data out of chat, URLs, model IDs and item names. Check generated instructions and command arguments before confirming.

The instance's `minecraft_ai_assistant/config/` folder stores endpoints, model IDs and credential references, including provider profiles. Keys are bound to the instance directory and full endpoint. If Windows Credential Manager is unavailable or a write fails, the new key lasts for this process only. To remove a key, select its endpoint or the search page in F8 and confirm deletion. Removing the JAR or config alone does not clear system credentials.

The assistant's `minecraft_ai_assistant/logs/diagnostics.log` records time, request ID, status category, duration and a short endpoint hash. Minecraft and other mods may log even private messages. Review logs before sharing. Cancelling cannot recall requests already delivered. Counts are not billing records. Provider policies govern retention.

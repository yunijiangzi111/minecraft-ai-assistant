# Minecraft AI Assistant 0.8.0

[中文](README.md) · [Latest published JAR](https://github.com/yunijiangzi111/minecraft-ai-assistant/releases/latest)

Install on the client with Minecraft 1.21.1, NeoForge 21.1.248 and Java 21. Close the game, remove older assistant JARs and put the new JAR in your instance’s `mods` folder.

## Look up a recipe without a key

Press **period** in game to open vanilla chat with `/ai ` and a trailing space. Press **comma** for the field terminal, or use **T → Terminal** or `/ai terminal`. Change the bindings in Controls. The assistant pauses conflicting shortcuts and suggests an available single key in local chat where possible. It leaves IME settings alone. Other input mods can still influence the active language.

Try `/ai local recipe crafting table` or `/ds local held`. The `local` prefix keeps a lookup offline, disarms the next search and prevents public chat or command execution, even for unknown questions. Regular questions still follow your sharing settings.

## Field terminal

- **Recipes and Plans** open the browser and up to 24 recent plans. Reopening checks current recipes and inventory. **Uses** shows matching products on screen. **Send to chat** prints a copy only to your own chat, even when Public is on.
- **Backpack** reads synced equipped storage on demand. Click an item for its recipes or refresh to recheck.
- **Map** tries Xaero's World Map and explains when it is unavailable. **Position** can mark up to 12 locations in the current session.
- **History** keeps up to 32 successful AI exchanges. **AI plans** filters these by keywords such as “recommend” and “suggest”. A draft waits for you to press Enter.
- **Palettes** offers six combinations of walls, pillars, roofs, foundations and lighting. Each links to recipes. No save scanning or automatic placement.
- **Gallery** previews up to 128 PNGs in reverse filename order from this instance's `screenshots` folder. Each must be at most 24 MiB, 8192 pixels per side and 16,777,216 pixels in total.

Plans, AI replies, model receipts and position marks stay in memory for the connection and clear on disconnect. The assistant does not append them to future model prompts.

## How much can I make?

These commands check your inventory, hotbar and readable equipped packs on demand. Results stay local and disarm the next search. Use `held` for the main-hand item. Refresh or reopen a plan after restocking.

| Command | Example |
| --- | --- |
| `/ai capacity torch` | Six coal, four charcoal and seven sticks cover 7 crafts or 28 torches. One more stick gets you to 32. Click **Plan for 32** to check that target. |
| `/ai machinecapacity create:precision_mechanism` | With 16 attempts at an independent 80% chance of one item each, the mean is 12.8. Targets of 11, 10 and 9 items meet 90%, 95% and 99% confidence respectively. **Plan for 11** checks the next target at 95%. |
| `/ai compareplans 17 create:brass_ingot` | Compares crafting and Create independently. Each page ranks up to four plans by total missing consumable items and previews the largest shortage. Pick a number for the full check. |

`capacity` tries standard crafting first and falls back to Create. Use `machinecapacity` to force processing. Append `#2` for the second plan, or the second page in `compareplans`. Plans share the same inventory snapshot and their outputs cannot be added together. Check machines, heating, fluids and retained tools separately. Rankings ignore rarity. A zero estimate means even one item falls below that confidence. Random targets display up to ≥9999. Fixed yields show the actual total. Next-target links stop at 9999.

## Missing materials, Create and JEI

- `/ai missing 3x64 torch` checks supplies for 192 torches. Use two positive integers separated by `x`, `X`, `×` or `*` without spaces in plan, view, missing, process, supplies or compareplans. The product must be at most 9999.
- Chinese batch questions work too. For example, `/ai 每批64支火把，做3批还缺什么？` checks inventory for a combined target of 192 torches. Separate the two parts with a comma.
- Try `/ai missing 65 torch`. In **Recipes → View**, click **Missing** for a stock check. Six coal, four charcoal and seven sticks cover 7 of the 17 crafts required. You still need 7 more coal or charcoal and 10 sticks. Each item can fill only one requirement, including when tags overlap.
- Try `/ai process 17 create:brass_ingot`. In **Recipes → Steps**, adjust the target to see equipment, heat, fluid quantities, inputs, byproducts or assembly loops as available. Switch to **Craft** when the item also has a crafting recipe. Append `#2` in chat to select another process.
- Try `/ai process 10 create:precision_mechanism`. For a five-loop recipe with an 80% success chance, each of the three supplied components is needed 50 times across ten attempts. Random outputs are never guaranteed. The displayed material budget covers attempts based on successful batch size.
- Try `/ai supplies 10 create:precision_mechanism` or click **Steps → Supplies**. Ten independent 80% attempts give a 10.74% chance of getting all ten. For a target of at least 95%, plan for 16 attempts (97.33% estimated), using 16 golden sheets and 80 of each component before inventory credit. The button cycles between 90%, 95% and 99%. Results are estimates. Assembly selects a whole output stack by weight. Other processing rolls once per item. The calculator considers only the first result and stops at one million attempts.
- Read **3/80** as 3 allocated out of 80 required. The footer counts batches covered by consumable items. Check fluids and retained tools separately. Click **Refresh** after restocking. If there is no standard crafting plan, `missing` and `plan` also try Create supplies and steps respectively.
- In a crafting or processing screen, click the target number, type 1–9999 and press Enter. Escape cancels the edit. Shift-click + or − for changes of 64.
- With JEI ready, click **JEI** on a search result for recipes, or Shift-click for uses. In chat use `/ai local jei held` or `/ai local jeiuses iron ingot`. In Supplies, click an ingredient icon to see recipes for the displayed item, or Shift-click for uses. JEI chooses the first category. Its own keys and transfer controls are unchanged.

Missing and Supplies check the 36 inventory and hotbar slots plus readable storage in your own functional Curios slots. The reader supports container components, the items and tools sections of Create: Storage and existing client snapshots of Sophisticated Backpacks matching the equipped UUID. Snapshots can lag. Unsynced or malformed packs are marked unreadable and excluded. Try opening the original mod's backpack and refreshing. Some versions and servers may never sync the contents.

The assistant skips offhand, nearby chests, machines and nested storage. The number of complete crafts is capped at the requested plan. Hover over a row for allocated quantities. Finished items and returned containers do not reduce the target.

The shortcuts above stay private and disarm the next search when submitted as commands. For unrecognized questions use the `local` prefix to prevent model, search or public fallback. Create and JEI are optional. The reference versions are Create 6.0.10 and JEI 19.39.0.369 for Minecraft 1.21.1. The calculator covers synced primary item outputs. Special components, fluid-only outputs and dynamic variants can be unavailable. It does not simulate entire factories, throughput, stress or tool wear.

## Crafting guide

Press **T** and click **Recipes**. Search part of a name or registry ID, or select **Held**. Use the mouse wheel or page arrows to browse. Enter opens the first result on the current page. Close the guide to return to the same results.

| Goal | Private command |
| --- | --- |
| Scale a recipe to 65 torches | `/ai local plan 65 torch` |
| Open an interactive diagram for 17 pistons | `/ai local view 17 piston` |
| View a crafting grid and optionally print it to private chat | `/ds local grid diamond pickaxe` |
| Choose the second stick recipe | `/ai local plan 12 stick #2` |
| Look up outputs using the held item | `/ai local uses held` |
| Group by output mod | `/ai local uses iron ingot @*` |
| Filter outputs by mod ID | `/ai local uses minecraft:iron_ingot @create` |

Click a grid slot to open its ingredient recipe with the required quantity, up to 12 levels deep. The upper-left arrow goes back. Click a material row to cycle alternatives, right-click to reverse. Top-right arrows switch plans. Adjust the target by 1 or hold Shift for 64. Targets range from 1 to 9999. With four torches per craft, a target of 65 takes 17 crafts and yields 68.

The guide counts gross inputs for one standard shaped or shapeless crafting step. It moves and crafts nothing. Try `/ai uses iron ingot` or `/ai what can I make with iron ingot?`. With no target, `/ai uses` looks up the held item or opens the browser if your hand is empty. Uses matches default states against synced ingredients and groups by output, five per page. Click the item name to open a guide, or append `#2` for page two. Special components, machine recipes and dynamic results may be missing. Use `/ai local recipe <ID>` to inspect synced recipe details.

## Ask your first question

1. Enter a world and press **F8**. Open **Provider** and choose a service. The settings screen uses English for non-Chinese game languages.
2. Choose a model or enter its exact ID. Paste your own API key in the masked field and click **Use for /ai**. API requests can incur charges.
3. To keep Qwen on `/ai`, select Qwen first. Then select DeepSeek and click **/ds only**. `/ds` always requires its own DeepSeek configuration. Neither command automatically switches providers or uses a paid fallback. Check `/ai status` and `/ds status` separately.
4. F8 shows the configured ID and the latest `model` returned for that configuration. Aliases appear exactly as returned. If there is no usable ID the interface says so. **Think** appears for verified combinations of endpoint and model ID. Click to cycle and save. **Default** leaves the choice to the service and may enable thinking. See the [DeepSeek settings](https://api-docs.deepseek.com/api/create-chat-completion/) and [Qwen settings](https://help.aliyun.com/zh/model-studio/qwen-api-via-openai-chat-completions).

## Providers

- OpenAI GPT uses an API key, independent of a ChatGPT subscription. Google Gemini and Anthropic Claude use their respective Chat Completions compatibility endpoints. Mistral AI uses La Plateforme.
- DeepSeek, Kimi (China), Qwen (Beijing), Xiaomi MiMo, Doubao (Ark Beijing) and Zhipu GLM are also available. Doubao accepts an Ark endpoint ID such as `ep-…`.
- Qwen presets are `qwen3.8-flash`, `qwen3.8-max` and `qwen4-max`. Existing IDs are preserved. The aliases `qwen-flash`, `qwen-plus` and `qwen-max` are [scheduled for retirement on March 1, 2027](https://help.aliyun.com/zh/model-studio/model-depreciation). Pick a replacement in F8 when ready.
- Choose MiniMax **CN** or **Global** to match your account. Each endpoint has a separate key.
- For another compatible provider, select **Custom** and enter the full trusted HTTPS Chat Completions URL. The endpoint must accept Bearer authentication and non-streaming responses. Availability and tool support vary by account, region and model.

## Privacy and controls

Keep **Public** off for private game chat. Your provider still receives the question and may receive relevant item, recipe, mod or command details. Command previews require confirmation. Use `/ai cancel` to dismiss a pending action, disarm search, cancel queued work and discard late replies. The mod tries to interrupt active requests. Sent requests can still be billed. Command planning can require two requests to the same model. A failed request stops there.

**Web search** sends one query to DeepSeek Search with a separate key. The model assigned to the command can summarize the results. Search and summary may each incur charges. Windows Credential Manager stores keys per instance and endpoint when available. Otherwise new keys last only for the current process.

Minecraft may log private chat locally. Paste credentials only into the F8 key fields. See [Data flow and storage](PRIVACY.md#english). Successful HTTP responses are limited to 1 MiB. Deadlines include the response body (60 seconds for chat, 20 for search).

## Local commands and language

The assistant uses Chinese for Chinese game locales and English for all other locales. Switch languages in Minecraft without restarting. Both command languages work in either mode. Item names come from game and mod language files. Use the full item ID when a name is ambiguous. Public messages keep the sender’s wording.

Turn off Search for local queries. These examples need no model key.

| Type in chat | Result |
| --- | --- |
| `/ai What am I holding?` | Main-hand item, count and durability |
| `/ai recipe held` | Recipes for the item in your main hand |
| `/ai recipe crafting table` or `/ai How do I craft a crafting table?` | Synced recipes and ingredients |
| `/ai recipe create:cogwheel` | Look up a modded item by registry ID |
| `/ai set time to day` or `/ai clear weather` | Preview a time or weather change |
| `/ai give me a diamond sword` | Preview a give command |
| `/ai clear night vision` or `/ai clear all effects` | Remove one active effect or all effects |
| `/ai teleport me to the nearest stronghold` | Single-player or local host with permission |
| `/ai run /time set noon` | Preview an explicit command, preserving its arguments |

Click **Confirm** to submit an action or use `/ai cancel`. The server checks permissions. More general requests and level proposals such as `/ai add 1 XP level` require an API key.

The bundled **ChatCmd** shortcuts are separate. Most submit immediately. Try `#time day`, `#weather clear`, `#gamemode creative`, `#give diamond_sword 1`, `#locate village`, `#effect speed 2 30`, or `#enchant sharpness5`. Bulk removal and full resets require a second step. Review the warning, then use `#confirm` or `#cancel`. Type `##` to send a literal leading hash. The standalone ChatCmd mod, if installed, takes over this shortcut.

## Core tests on Windows

The Gradle build uses JDK 21, Gradle 9.2.1 and a PCL 1.21.1 / NeoForge 21.1.248 installation. Use `gradle "-PinstanceDir=YOUR_INSTANCE" --offline clean build`. The official build compiles an optional plugin against `mods/jei-1.21.1-neoforge-19.39.0.369.jar`. Override this with `-PjeiApiJar=PATH`. With no default JAR or override, the build skips the JEI plugin. No third-party mod classes are bundled.

With JDK 21 and Python 3.10+, run `python scripts/test-core.py` from the repository root. It verifies the SHA-256 of Gson 2.10.1 and JNA 5.14.0 from Maven Central. Pass a directory containing those JARs for offline use. [CI](https://github.com/yunijiangzi111/minecraft-ai-assistant/actions/workflows/core.yml) runs this suite on pushes to main and pull requests. It uses local HTTP fixtures and temporary Windows test credentials. It does not start Minecraft or verify the full game build.

Keep API keys, personal configuration and raw logs out of issues. See [data handling](PRIVACY.md#english).

# Minecraft AI Assistant 0.7.2

[中文](README.md) · [Latest published JAR](https://github.com/yunijiangzi111/minecraft-ai-assistant/releases/latest)

Install on the client with Minecraft 1.21.1, NeoForge 21.1.248 and Java 21. Close the game, remove older assistant JARs and put the new JAR in your instance’s `mods` folder.

## Look up a recipe without a key

Type `/ai local recipe crafting table` or `/ds local held`. This read-only lookup stays private even with Public on. It disarms the next search and never falls back to an API or an action. The Public setting still applies to subsequent regular questions. For sharing, turn Search off, turn Public on and type `/ai recipe crafting table`.

## Crafting guide

Press **T** and click **Recipes**. Search part of a name or registry ID, or select **Held**. Use the mouse wheel or page arrows to browse. Enter opens the first result on the current page. Close the guide to return to the same results.

| Goal | Private command |
| --- | --- |
| Scale a recipe to 65 torches | `/ai local plan 65 torch` |
| Open an interactive diagram for 17 pistons | `/ai local view 17 piston` |
| See the grid in chat | `/ds local grid diamond pickaxe` |
| Choose the second stick recipe | `/ai local plan 12 stick #2` |
| Look up outputs using the held item | `/ai local uses held` |
| Group by output mod | `/ai local uses iron ingot @*` |
| Filter outputs by mod ID | `/ai local uses minecraft:iron_ingot @create` |

Click a grid slot to open its ingredient recipe with the required quantity, up to 12 levels deep. The upper-left arrow goes back. Click a material row to cycle alternatives, right-click to reverse. Top-right arrows switch plans. Adjust the target by 1 or hold Shift for 64. Targets range from 1 to 9999. With four torches per craft, a target of 65 takes 17 crafts and yields 68.

The guide counts gross inputs for one standard shaped or shapeless crafting step. It does not inspect inventory, subtract returned containers or craft items. Uses checks default item states against synced ingredients and groups by output ID, five per page. Click a number to see recipes, or append `#2` for the second page. Special components, machine recipes and dynamic results may be missing. Try `/ai local recipe <ID>` for available details. Keep the `local` prefix to avoid sending a regular question or web search.

## Ask your first question

1. Enter a world and press **F8**. Open **Provider** and choose a service. The settings screen uses English for non-Chinese game languages.
2. Choose a model or enter the exact model ID from your provider. Paste your own API key in the masked field and click **Save & use**. API usage can incur charges.
3. Type `/ai status` to verify your selection. Try `/ai How does a redstone comparator work?`. The old `/ds` command uses the same settings.

## Providers

- OpenAI GPT uses an API key, independent of a ChatGPT subscription. Google Gemini and Anthropic Claude use their respective Chat Completions compatibility endpoints. Mistral AI uses La Plateforme.
- DeepSeek, Kimi (China), Qwen (Beijing), Xiaomi MiMo, Doubao (Ark Beijing) and Zhipu GLM are also available. Doubao accepts an Ark endpoint ID such as `ep-…`.
- Choose MiniMax **CN** or **Global** to match your account. Each endpoint has a separate key.
- For another compatible provider, select **Custom** and enter the full trusted HTTPS Chat Completions URL. The endpoint must accept Bearer authentication and non-streaming responses. Availability and tool support vary by account, region and model.

## Privacy and controls

Keep **Public** off for private game chat. Your provider still receives the question and may receive relevant item, recipe, mod or command details. Command previews require confirmation. Use `/ai cancel` to dismiss a pending action, disarm search, cancel queued work and discard late replies. The mod tries to interrupt active requests. Sent requests can still be billed. Planning, retries and fallback chat may incur extra requests.

**Web search** sends the next query to DeepSeek Search using a separate key. Your active model can summarize the results. Windows Credential Manager stores keys per instance and endpoint when available. Otherwise keys last only for the current session.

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

With JDK 21 and Python 3.10+, run `python scripts/test-core.py` from the repository root. It verifies the SHA-256 of Gson 2.10.1 and JNA 5.14.0 from Maven Central. Pass a directory containing those JARs for offline use. [CI](https://github.com/yunijiangzi111/minecraft-ai-assistant/actions/workflows/core.yml) runs this suite on pushes to main and pull requests. It uses local HTTP fixtures and temporary Windows test credentials. It does not start Minecraft or verify the full game build.

Keep API keys, personal configuration and raw logs out of issues. See [data handling](PRIVACY.md#english).

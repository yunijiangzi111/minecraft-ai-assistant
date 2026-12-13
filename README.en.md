# Minecraft AI Assistant 0.6.0

[中文](README.md) · [Download the JAR](https://github.com/yunijiangzi111/minecraft-ai-assistant/releases/tag/v0.6.0)

Install on the client with Minecraft 1.21.1, NeoForge 21.1.248 and Java 21. Close the game, remove older assistant JARs and put the new JAR in your instance’s `mods` folder.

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

Keep **Public** off for private game chat. Your provider still receives the question and may receive relevant item, recipe, mod or command details. Command previews require confirmation. Use `/ai cancel` to dismiss a pending action. Planning, retries and fallback chat may incur extra requests.

**Web search** sends the next query to DeepSeek Search using a separate key. Your active model can summarize the results. Windows Credential Manager stores keys per instance and endpoint when available. Otherwise keys last only for the current session.

English coverage includes setup, the toolbar and basic command help. Some local commands, diagnostics and game messages remain in Chinese.

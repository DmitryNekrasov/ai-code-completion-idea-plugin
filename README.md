# IntelliJ IDEA AI Code Completion Plugin

Implementation of IntelliJ IDEA code completion plugin using a local LLM.

### Overview

The plugin shows inline code completion suggestions from a local [Ollama](https://ollama.com/) model. A suggestion appears as gray text at the caret, and `Tab` inserts it. A request goes through these steps:

1. Enablement check. After each typed character the plugin looks at the characters around the caret and skips positions where a suggestion is rarely useful, for example inside an identifier or a literal, or right after `;`, `{` or `)`. Paste and other changes that are not typing don't start a request.
2. Debounce. The request waits 150 ms, so fast typing gives one request instead of one per key. A newer request cancels the older one, and the HTTP request to Ollama is cancelled with it, so Ollama stops generating.
3. Context. The plugin takes the text before the caret, about 4 KB starting at a line boundary, and about 600 characters after the caret. For text that takes many tokens, like a table of numbers or Korean prose, it takes less, so that the prompt fits into the 4096-token context of Ollama. The start of the text before the caret moves only in 1 KB steps, so Ollama can reuse its prompt cache between keystrokes.
4. Cache query. If exactly the same context was completed before with the same model, the cached suggestion is used, this is a cache hit. Otherwise it is a cache miss, and the plugin asks the model.
5. Model query. The plugin uses the native fill-in-the-middle mode of the Ollama `/api/generate` endpoint, with a token limit and stop sequences. For codellama after a bracket, an operator or a space, it writes the prompt itself with the text after the caret first, since in the order of the Ollama template codellama suggests unrelated code there. In the middle of a line the suggestion is limited to the rest of the line, at the end of a line it can take several lines.
6. Suggestion processing. The plugin removes end-of-text markers, keeps the leading whitespace, and cuts the text that repeats what already follows the caret, like a closing parenthesis or brace. If you rarely accept suggestions, a multi-line suggestion is shortened to its first statement, see `AICCStatisticAnalyzer`.
7. Statistics. The plugin counts shown and accepted suggestions and the response time of the model.

You can also ask for a suggestion at any position with Code -> Code Completion -> Call Inline Completion (`Shift+Alt+\`).

The status bar shows whether Ollama answers, like `AICC: OK` or `AICC: Offline`, and its tooltip shows the server, the model and the cache hits and misses. Clicking it, or Tools -> AI Code Completion Statistics, opens the statistics. If Ollama is not running or the model is not installed, a notification says so and links to the settings.

For more information, you can review the documentation provided in the source code.

### Settings

Settings -> Tools -> AI Code Completion has 2 fields:
- Ollama server URL, `http://localhost:11434` by default.
- Model, `codellama:7b-code` by default. Any Ollama model that supports fill-in-the-middle works, for example `qwen2.5-coder:1.5b`. The model has to be pulled first.

### How to use

1. Install local Ollama server. You need to go to the [Ollama website](https://ollama.com/), download and install Ollama for your operating system. An example of how to do this for Linux:
```bash
curl -fsSL https://ollama.com/install.sh | sh
```
2. Check that the Ollama server is available. To do this, follow the link -  [localhost:11434](http://localhost:11434/), you should see the following message in the browser:
```
Ollama is running
```
3. Pull `codellama:7b-code` model, or another model that supports fill-in-the-middle:
```bash
ollama pull codellama:7b-code
```
4. Check that the model has been successfully pulled. To do this, run the command:
```bash
ollama list
```
You should see output similar to the following:
```
NAME             	ID          	SIZE  	MODIFIED   
codellama:7b-code	fc84f39375bc	3.8 GB	5 days ago
```
5. Download `ai-code-completion-idea-plugin-<version>.zip` of the latest version from the Releases section (the `.jar` works too), or build it with `./gradlew buildPlugin`, the zip is then in `build/distributions`.
6. Open IntelliJ IDEA, Choose **Settings -> Plugins -> Gear-Icon -> Install Plugin from Disk...**, and select the downloaded plugin.
   
   ![settings_window](settings_window.png "Settings")
<p align="center">
  <img src="choose_plugin_window.png" alt="Choose Plugin"/>
</p>
7. Enjoy AI autocompletion!

<p align="center">
  <img src="hello_world.png" alt="Work of plugin"/>
</p>

Follow this link to see a demo of the plugin: https://youtu.be/gaeU0-J7M0o

To test the plugin I used code from this repository: https://github.com/DmitryNekrasov/math-misc

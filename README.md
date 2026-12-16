# VECTOR

Client-side Minecraft roleplay assistant for Fabric.

## Target

- Minecraft 1.20.4
- Fabric Loader 0.15.x
- Java 17

## Current prototype

- Configurable push-to-talk key (default: V; change it in Minecraft Controls).
- Microphone is opened only while the push-to-talk key is held.
- Russian speech recognition runs locally through Vosk. Raw microphone audio is not sent to an API.
- Recognized text is displayed in Minecraft chat.
- HUD shows a recording indicator while the key is held.

## Install and test

1. Install Fabric Loader for Minecraft 1.20.4 and Java 17.
2. Download a Russian Vosk model from https://alphacephei.com/vosk/models (the small Russian model is sufficient for the first test).
3. Extract the model folder to `config/vector/vosk-model-ru`. The folder must contain Vosk model files directly, not another nested model directory.
4. Put the built `vector-0.1.0.jar` into the Minecraft `mods` folder.
5. Launch the game, join a world/server, hold V (or your configured key), speak, then release it. The recognized text appears in chat.

The first recognition may take a moment while the model is loaded. A microphone and OS permission to use it are required.


## Cloud text-to-speech (Google Cloud WaveNet)

VECTOR can use Google Cloud Text-to-Speech for natural Russian speech. Microphone recognition remains local through Vosk; only assistant reply text is sent to Google for synthesis.

The voice menu includes four Russian WaveNet voices:
- `ru-RU-Wavenet-A` — female
- `ru-RU-Wavenet-B` — male
- `ru-RU-Wavenet-C` — female
- `ru-RU-Wavenet-D` — male

### Setup

1. Create a Google Cloud project, enable Cloud Text-to-Speech, and configure billing with the account owner's permission.
2. Create an API key restricted to the Cloud Text-to-Speech API. A key stored in a client-side mod can be extracted; for public distribution, use a backend proxy rather than sharing a personal key.
3. Open VECTOR → VOICE, paste the key into the Google Cloud API Key field, and press Save.
4. Enable TTS and select a voice. Selecting a voice plays a short preview.

Google's synchronous API accepts up to 5,000 bytes per request. VECTOR splits long replies into smaller sequential requests and plays the resulting audio in order. Check current pricing and set budget alerts/quotas before use.

## Build

Use JDK 17 and Gradle 8.6:

```bash
gradle build
```

The mod JAR is generated in `build/libs/`.

A GitHub Actions build runs on pushes and pull requests. Its build artifact can be downloaded from the Actions run.

## Planned next

- Groq primary / Gemini fallback provider layer (credentials stored locally, never committed).
- Validated command intents before any Minecraft action.
- Separate inventory, RP binder, and faction modules.

Never commit API keys, passwords, or other secrets.

#я долбаеб

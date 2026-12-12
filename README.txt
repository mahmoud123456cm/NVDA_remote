Voxlink v3.8 (project NvdaPocket) - Android controller for NVDA Remote.
The name shown on the phone is app_name in app/src/main/res/values/strings.xml. The package id stays com.example.nvdapocket so updates install over older builds.
Build: push to GitHub (Actions builds it) or run build.ps1 / build.sh.
The APK is signed with the key in app/nvdapocket.jks so later builds install over earlier ones.
Each GitHub build also creates a Release you can download on the phone.

Screens (two rows of tabs, no scrolling tab strip; the second row shows the pages of the chosen tab):
- Connect: Server, Network.        - Control: Gestures, Keys, Clipboard, Macros.
- NVDA: Commands, Browse, Objects, Windows.   - Voice: Listen, Engine, Wake word, Commands.
- Settings: Speech, Cues, General, Backup, Help (support contact, problem log).
The status line at the top is green when connected, amber while connecting or reconnecting, red after a certificate problem.

Code layout (app/src/main/java/com/example/nvdapocket):
- Remote.kt          the one entry point the screens use; it only wires the parts below together.
- Connection.kt      TLS link to the relay: certificate pinning, reconnecting, keep-alive, network watching, sending.
- SpeechOutput.kt    the phone's text-to-speech: engine, voice, speed, pitch, queue, mute.
- ClipboardBridge.kt clipboard text in both directions, including the "NVDA+C" capture fallback.
- KeySender.kt       key presses, typed text, held modifiers, macro recording.
- KeyCodes.kt        pure character-to-key table (unit tested in app/src/test).
- Haptics.kt         vibration.
- tabs/              one class per main tab; a tab with several pages overrides pages and buildPage.
Unit tests run in the GitHub build before the APK is made (gradle testDebugUnitTest).

New in 3.2:
- Gesture mode (Control tab): the whole screen is the gesture pad. Press Back twice to leave. Practice mode says what each gesture is.
- Connection: backoff reconnect, reconnect when the network returns, keep-alive, certificate remembered on first use,
  encrypted saved keys, connection history.
- Macro editor: edit steps, several phrases, wait steps, convert recordings, import and export.
- Recorded voice cues (app/src/main/res/raw) replace spoken status messages.
- Voice commands listen continuously, also in the background.
- Fixed: tabs can no longer scroll out of view; on-screen keys (F3 etc.) work with a tap or a screen reader double tap.

New in 3.3:
- Speech engine and voice can be chosen inside the app (Settings) and apply at once.
- Sound effects with the voice cues, with a cue style setting (sound and voice / voice only / sound only).
- Support (now Settings, Help): WhatsApp and email, with a ready-made message that can include app and phone details.
- New app name.

New in 3.4 (connection fixes):
- Fixed the repeated "Connection lost": the watchdog cut quiet but healthy connections after about 90 s of silence from the relay.
  It now only reconnects when the relay is known to answer pings (3 answered in a row) and the keep-alive setting is on.
- A network change no longer drops a working connection at once: the link is checked with a ping first.
- Failed sends are noticed straight away and trigger a reconnect.
- The TLS handshake has a 15 s timeout.
- Connection history now says how long the connection lasted before it was lost.

New in 3.5:
- All installed speech engines are now listed and the system default engine is used (the manifest was missing the TTS_SERVICE query,
  so Android 11+ hid every engine except Google's).
- Speech from the PC is spoken on its own thread, so a slow speech engine can no longer stall the connection. If the engine falls
  behind, old queued speech is dropped so you always hear the latest text.
- One bad message or an error while speaking can no longer drop the connection.
- The first reconnect after a drop happens after 1 second instead of 2.

Voice accuracy (offline engine):
- The offline recogniser is now restricted to the words that can be a command (keys, modifiers, numbers, built-in phrases, your macro phrases, the wake word),
  so short commands are no longer confused with similar-sounding words. Anything outside that list ("type hello", dictation) still uses open recognition.
- If the wake-word detector heard the wake word but the full text spelled it differently, the command is no longer dropped silently.
- Automatic gain control is switched on for the microphone when the phone offers it.

New in 3.7:
- New name: Voxlink, with a launcher icon (before, the app had none) and its own Quick Settings and notification icons.
- Voice bug: the offline recogniser could never hear a command word that is missing from the voice model's word list, because Vosk
  drops such words from the command list without any warning. The app now reads the model's own word list (graph/words.txt),
  offers each command in several spoken forms (nvda / n v d a / insert, numpad / number pad, backspace / back space ...), uses only
  the forms the model knows, and shows the words it cannot hear in the Voice tab and in the connection history.
- The command recogniser is built before the microphone starts, so the first words after the wake word are no longer lost.
- A sure match from the command list is tried first; a doubtful one is tried after the open recogniser's text, and no reading is thrown away.
- Misheard words are repaired (coffee -> copy, tap -> tab, select hall -> select all). Setting: Voice tab, Misheard words (Off / Normal / Forgiving).
- The wake word is now matched as a whole word. Before, a wake word such as "text" matched the recogniser's own JSON and fired constantly.
  A wake word that is not in the voice model is now reported instead of silently never working.
- Symbols by voice: slash, backslash, left/right bracket, comma, period, minus, equals, semicolon, quote, backtick, and the Shift ones:
  parentheses, braces, colon, question mark, exclamation mark, at sign, hash, dollar sign, percent sign, caret, ampersand, asterisk,
  underscore, pipe, tilde (was sent without Shift), double quote, less than, greater than, plus sign. French and Arabic names too.
- Dictation: spoken punctuation (comma, period, question mark, new line, new paragraph, dot, slash, at sign, parentheses, quotes ...) with
  correct spacing. Words with accents or Arabic letters can not be typed as key presses, so they go through the PC clipboard.
- (An optional larger English voice model was added here and removed again in 3.8, see below.)
- Voice commands for the app: connect, disconnect, status (says the connection state), mute, unmute, toggle mute, gesture mode.
  "mute speech" and "unmute speech" now mute and unmute when said by voice (gestures and macros keep the old toggle).
- Quick Settings tile "Voice commands" starts and stops voice. Setting: start voice automatically when you connect.
- In-app updates: the app finds the newest GitHub release, downloads the APK itself, checks it is this app, newer, and signed with the
  same key, and hands it to Android's installer. No browser needed. It also checks when the app opens (at most every 6 hours).
- Starting the connection service from the background (a voice command with the app closed) no longer risks a crash.
- "num pad 5" now means numpad 5, not the digit 5.

New in 3.8:
- The larger English voice model is gone: it was too slow on phones. Its files are deleted from the phone at the next start to free the space.
- Welcome screen on first run: choose between downloading the offline voice model (shows the size for the chosen language) or using the
  online Android recognizer, or decide later. People who already have a voice model or picked an engine are not asked.
  It can be opened again from Settings, Welcome screen.

Voxlink 3.8

- New first-run welcome screen: download the offline voice model or use the online recognizer.
- Removed the larger English voice model (too slow). Its files are deleted to free space.
- Includes everything from 3.7: voice fixes, symbols by voice, spoken punctuation, voice tile, in-app updates.

Also in this build:
- The screens are split into pages with a second row of tabs (for example Control: Gestures, Keys, Clipboard, Macros) instead of one long scrolling screen. TalkBack reads each as "tab, selected".
- The status line is colour coded (green connected, amber reconnecting, red certificate problem).
- Internal: the connection code is split into Connection, SpeechOutput, ClipboardBridge and KeySender, with unit tests for the key table.

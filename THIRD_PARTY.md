# Компоненты и уведомления

В Android-приложении используются следующие компоненты по лицензии Apache License 2.0.

- [Vosk Android 0.3.75](https://github.com/alphacep/vosk-api) и [vosk-model-small-ru-0.22](https://alphacephei.com/vosk/models) от Alpha Cephei.
- [JNA 5.18.1](https://github.com/java-native-access/jna) от авторов Java Native Access. Используется вариант Apache License 2.0.
- [ZXing Core 3.5.3](https://github.com/zxing/zxing) от авторов ZXing.

В Windows-приложение встроен [QRCoder 1.6.0](https://github.com/codebude/QRCoder) от Raffael Herrmann по лицензии MIT. Её текст включён в ресурсы EXE.

Русские ответы синтезированы локально. Для создания голоса по описанию использована [Qwen3-TTS VoiceDesign 1.7B](https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign), для отдельных реплик — [Qwen3-TTS Base 0.6B](https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-Base). Модели Qwen Team и сборки ONNX от QWEN TTS Studio ([VoiceDesign](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-1.7B-VoiceDesign-ONNX), [Base](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-0.6B-Base-ONNX)) опубликованы под Apache License 2.0. Веса Qwen и скрипты стороннего движка загружаются отдельно, на телефон они не устанавливаются.

Тексты лицензий находятся в [Apache-2.0.txt](licenses/Apache-2.0.txt) и [QRCoder-MIT.txt](licenses/QRCoder-MIT.txt). Эти лицензии относятся к соответствующим сторонним компонентам.

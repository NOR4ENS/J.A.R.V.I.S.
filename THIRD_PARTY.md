# Компоненты и уведомления

## Приложения

В Android-приложении используются следующие компоненты по лицензии Apache License 2.0.

- [Vosk Android 0.3.75](https://github.com/alphacep/vosk-api) и [vosk-model-small-ru-0.22](https://alphacephei.com/vosk/models) от Alpha Cephei.
- [JNA 5.18.1](https://github.com/java-native-access/jna) от авторов Java Native Access. Используется вариант Apache License 2.0.
- [ZXing Core 3.5.3](https://github.com/zxing/zxing) от авторов ZXing.

В Windows-приложение встроен [QRCoder 1.6.0](https://github.com/codebude/QRCoder) от Raffael Herrmann по лицензии MIT. Её текст включён в ресурсы EXE.

## Синтез речи

Для синтетического образца `voice/public.wav` использована [Qwen3-TTS VoiceDesign 1.7B](https://huggingface.co/Qwen/Qwen3-TTS-12Hz-1.7B-VoiceDesign) с описанием голоса из `voice/design.json`. С помощью [Qwen3-TTS Base 0.6B](https://huggingface.co/Qwen/Qwen3-TTS-12Hz-0.6B-Base) подготовлены 92 русские реплики Android. Эту же модель использует дополнительный модуль озвучки ответов ИИ на ПК.

Модели Qwen Team, их преобразования в ONNX и скрипты движка от QWEN TTS Studio ([VoiceDesign](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-1.7B-VoiceDesign-ONNX), [Base](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-0.6B-Base-ONNX)) опубликованы под Apache License 2.0. Ревизии и контрольные суммы перечислены в `voice/models.json`. Веса и скрипты движка загружаются отдельно на ПК.

При подготовке Voice Tools пользователь устанавливает зависимости из `voice/requirements.txt` в отдельное окружение Python. Для синтеза используются NumPy 2.4.6 и SciPy 1.17.1 (BSD с дополнительными лицензиями включённых компонентов), ONNX Runtime 1.32.0 (MIT) и Hugging Face Tokenizers 0.22.2 (Apache License 2.0). Уведомления и точные условия для каждой установленной сборки находятся в метаданных и файлах лицензий пакета. Библиотеки Python и веса Qwen не входят в APK, EXE и архив Voice Tools.

## Инструменты тестирования

Для тестов на JVM загружается `android-json` из [списка зависимостей](tools/dependencies.json). Для тестов интерфейса используются Robolectric, JUnit и [зависимости тестового стенда](tests/ui/dependencies.json). В APK и EXE они не включаются.

## Тексты лицензий

[Apache-2.0.txt](licenses/Apache-2.0.txt) и [QRCoder-MIT.txt](licenses/QRCoder-MIT.txt) относятся к соответствующим сторонним компонентам. В APK текст Apache License 2.0 находится в `assets/LICENSE.txt`, в архиве Voice Tools — в `Apache-2.0.txt`.

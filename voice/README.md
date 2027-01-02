# Jarvis Voice Tools

Утилита для Windows x64 создаёт русские WAV на процессоре через Qwen3-TTS и ONNX Runtime. Для установки приложения и сборки с готовыми ответами она не нужна. Синтез локальный. Сеть требуется для установки пакетов и загрузки моделей. Используйте только собственные записи или аудио с разрешением диктора.

## Подготовка

Откройте PowerShell в каталоге с `make_voice.py`. Для архива Voice Tools это папка после распаковки, в репозитории это `voice`. Используйте Python 3.11 x64.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
.\.venv\Scripts\python.exe fetch_models.py clone
```

Файлы модели Base займут около 2 ГБ. Скрипт использует `curl.exe` и проверяет SHA-256 весов и кода движка из `models.json`. Кэш находится в `models`, его можно перенести через переменную `JARVIS_VOICE_CACHE`. В Git веса не включаются.

## Собственная реплика

Подготовьте `sample.wav` с чистой речью одного человека от 3 до 15 секунд. Запишите точную расшифровку в `sample.txt` в UTF-8. Уберите музыку и шумы. В команде ниже можно заменить текст.

```powershell
.\.venv\Scripts\python.exe make_voice.py sample.wav sample.txt --text "К вашим услугам, сэр."
```

Перенесите `my-voice/reply.wav` на телефон, выберите нужную команду и нажмите **Добавить свой звук**. Для другого дубля добавьте `--seed 72`. Для отдельной папки используйте `--out take2`. Существующие файлы с тем же именем в выходной папке перезаписываются.

## Синтетический голос без записи диктора

Для создания образца по описанию из `design.json` нужна ещё модель VoiceDesign, около 3 ГБ. Параметр `both` загрузит и проверит обе модели. Образец и расшифровка появятся в `my-voice`.

```powershell
.\.venv\Scripts\python.exe fetch_models.py both
.\.venv\Scripts\python.exe make_voice.py --design
.\.venv\Scripts\python.exe make_voice.py my-voice/sample.wav my-voice/sample.txt listen fine n17
```

Уберите имена `listen fine n17`, чтобы сгенерировать все 79 ответов из `phrases.json`. Параметры по умолчанию соответствуют голосу публичной версии. Прослушайте результат, проверьте ударения и числа. Синтез может отличаться на разных компьютерах.

Для замены приветствия без пересборки используйте **Настройки → Голос и чувствительность → Заменить «Слушаю, сэр»**. Для своего APK скопируйте выбранные WAV в `voice/default` с сохранением имён, затем соберите из корня `python build.py android`. Формат файлов для сборки — 24 кГц, моно, PCM 16 бит. Папка `default` отслеживается Git. Личные ответы и образцы держите за пределами публикуемого репозитория.

## Источники

Используются [Qwen3-TTS Base 0.6B](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-0.6B-Base-ONNX) и [VoiceDesign 1.7B](https://huggingface.co/iNdioNicarao/Qwen3-TTS-12Hz-1.7B-VoiceDesign-ONNX), преобразования ONNX и движки QWEN TTS Studio. Лицензия сторонних моделей и движков — Apache License 2.0.

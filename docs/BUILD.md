# Сборка из исходников

Скрипт рассчитан на Windows x64. Рабочий каталог может содержать пробелы. Для обычной сборки не нужны Gradle, Qwen и Python-пакеты синтеза речи.

## Подготовка

- Установите [Python 3.11 x64](https://www.python.org/downloads/windows/), [JDK 17](https://adoptium.net/temurin/releases/?version=17) и [.NET Framework 4.8](https://dotnet.microsoft.com/download/dotnet-framework/net48). Проверьте наличие `curl.exe` и системного компилятора `Microsoft.NET/Framework64/v4.0.30319/csc.exe` в папке Windows.
- Для APK через [Android SDK Manager](https://developer.android.com/tools/sdkmanager) установите **Android SDK Platform 35** и **Build Tools 35.0.1**. Примите условия Android SDK в стандартном установщике. Из командной строки можно использовать `sdkmanager "platforms;android-35" "build-tools;35.0.1"`.
- Укажите `JAVA_HOME`, если JDK не в PATH. Для нестандартного расположения SDK задайте `ANDROID_HOME`. По умолчанию используется `%LOCALAPPDATA%\Android\Sdk`. Для отдельных каталогов можно задать `JARVIS_PLATFORM` на папку с `android.jar` и `JARVIS_BUILD_TOOLS` на папку с `aapt2.exe`.

## Команды PowerShell в корне репозитория

```powershell
python --version
python build.py all
```

| Команда | Результат |
| --- | --- |
| `python tools/fetch.py` | Загрузить все пять зависимостей и проверить SHA-256 |
| `python build.py test` | Тесты Java и C#, QR и WAV. Android SDK не требуется |
| `python build.py windows` | Только `dist/JarvisPC.exe`. JDK и Android SDK не требуются |
| `python build.py android` | Только подписанный `dist/Jarvis.apk` |
| `python build.py all` | Тесты, обе программы и `dist/SHA256SUMS.txt` |
| `python tools/release.py` | Сборка и комплект для публикации из чистого Git-репозитория |

Скрипт загружает JNA, Vosk, ZXing, QRCoder и русскую модель Vosk по адресам из [dependencies.json](../tools/dependencies.json). Для сборки без сети заранее заполните `.cache` командой `python tools/fetch.py`. При несовпадении хеша загрузка останавливается. Проверьте источник перед заменой файлов или обновлением хешей.

### Подпись и обновления

При первой сборке APK создаётся отдельный локальный ключ в `%LOCALAPPDATA%\JarvisBuild\signing`. Переменная `JARVIS_SIGN_DIR` позволяет заранее указать другой каталог за пределами репозитория. Файлы `jarvis.p12` и `password.txt` нужны для будущих обновлений. Пароль хранится в открытом виде, защитите оба файла и сделайте закрытую резервную копию. Никому не отправляйте их. Для новой версии увеличьте `versionCode` в манифесте и используйте тот же ключ. У сборок разных авторов подписи будут различаться.

Проверить APK можно через `apksigner verify --verbose --print-certs dist/Jarvis.apk`. В сборке используются подписи v2 и v3. Для EXE сертификат Authenticode не предусмотрен. Сверяйте SHA-256 скачанных файлов с опубликованным списком, например `Get-FileHash .\dist\JarvisPC.exe -Algorithm SHA256`.

## Что проверяется

Тесты используют вымышленные значения. Java проверяет распознавание команд по тексту, альтернативные формулировки, отмену, пакет пробуждения и разбор QR. C# проверяет сообщения, подписанные кодом Java, временное окно и защиту от повторной обработки. Java читает QR из QRCoder через ZXing и проверяет подписанные ответы со списком программ, включая кириллицу и пустой список. Эти проверки не отправляют команды в сеть, не запускают программы из списка и не выключают компьютер.

На реальном телефоне отдельно проверьте разрешения, прослушивание с заблокированным экраном, громкость, сканирование QR и отмену голосового запроса. Для проверки связи с ПК начните с безопасной команды «Открой проводник». Инструкции по пробуждению приведены [отдельно](WAKE_ON_LAN.md).

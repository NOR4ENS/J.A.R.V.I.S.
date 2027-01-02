# Публикация J.A.R.V.I.S.

## Карточка проекта

**Название** — `J.A.R.V.I.S`

**Описание** — Голосовое управление Windows со старого Android-телефона. Офлайн-распознавание русской речи, Wake-on-LAN и собственные команды в домашней сети.

**Темы** — `android`, `windows`, `voice-assistant`, `vosk`, `wake-on-lan`, `offline`, `russian`, `qwen3-tts`.

## Подготовка

1. Решите, какую лицензию дать собственному коду. Для сторонних компонентов сохраните уведомления и тексты в каталоге `licenses`. Проверьте права на каждую добавленную запись.
2. Из корня репозитория проверьте `git status` и `git ls-files`. Не включайте локальные модели, исходные записи, параметры устройств, QR-коды и ключи подписи. Не добавляйте в Git каталог `dist`.
3. Если готового комплекта ещё нет, запустите `python tools/release.py` из чистого рабочего дерева. Скрипт проверит файлы, запустит тесты и сборку, создаст архив Git и подготовит файлы для Releases. Если папка этой версии уже есть, сохраните её отдельно перед повторной сборкой.
4. Проверьте суммы файлов. Отдельно запустите `python tests/ui/run.py` и выполните [проверки на устройствах](BUILD.md). Сверьте версию и тег с коммитом, из которого собраны приложения. Тег `v0.4.3` соответствует комплекту с Android 0.4.3 и Jarvis PC 0.4.1.

## Отправка на GitHub

Создайте пустой репозиторий под своим аккаунтом. Выберите видимость, не добавляйте стартовые файлы поверх готовой истории. Проверьте `git tag --list`. Если тега ещё нет, создайте его на проверенном коммите через `git tag v0.4.3`. Значения `git rev-parse HEAD` и `git rev-list -n 1 v0.4.3` должны совпадать.

Когда будете готовы опубликовать проект, выполните в PowerShell из папки с `.git`. Если подключение уже настроено, команда обновит его адрес. Вставляйте адрес только своего репозитория.

```powershell
git remote -v
$repoUrl = Read-Host "Вставьте URL своего пустого репозитория GitHub"
if ((git remote) -contains 'origin') {
    git remote set-url origin $repoUrl
} else {
    git remote add origin $repoUrl
}
git push -u origin main
git push origin v0.4.3
```

В **Releases** создайте черновик с тегом `v0.4.3`, отметьте предварительную версию и используйте [готовый текст](RELEASE_NOTES.md). Приложите содержимое `dist/J.A.R.V.I.S-v0.4.3`. Откройте черновик и проверьте ссылки и комплект перед публикацией.

- [Добавление локального проекта](https://docs.github.com/en/migrations/importing-source-code/using-the-command-line-to-import-source-code/adding-locally-hosted-code-to-github)
- [Управление релизами](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository)
- [Лицензирование репозитория](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/customizing-your-repository/licensing-a-repository)

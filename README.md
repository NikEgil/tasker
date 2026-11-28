# Tasker

Кроссплатформенный менеджер задач и проектов: **Windows** (Python + веб-интерфейс)
и **Android** (Kotlin + Jetpack Compose). Обе версии работают с одной и той же
схемой базы SQLite и синхронизируются через ваш собственный **SFTP-сервер**.

- Windows: `1.16.1`
- Android: `1.9.4` (`com.negil.tasker`)

## Возможности

- Проекты с цветами, порядком и архивированием.
- Задачи: статусы (Срочно / Потом / Сделано), сроки, описание, позиция.
- Заметки в проекте с вложениями: фото, видео и любые файлы.
- Календарь: месяц, неделя, рабочие дни, перетаскивание и растягивание задач.
- Виджеты на Android.
- Тёмная и светлая тема, настройка размера текста.
- Синхронизация по **SFTP (SSH)** с закреплением SHA-256 отпечатка ключа.

## Синхронизация

Работает только через ваш SFTP-сервер (SSH, логин/пароль). Яндекс Диск и
Google Диск из проекта убраны.

- Хранилище на сервере — единый формат для Windows и Android:

```text
tasker/
  tasker.db
  sync-meta.json
  tasker_files/
    Проект/
      имя_файла_дата.ext
```

- Подтверждение ключа сервера: при первом подключении показывается и
  закрепляется SHA-256 отпечаток; при его изменении подключение блокируется.
- Прогресс загрузки и скачивания, фоновая отправка на Android с уведомлением.
- Вложения передаются потоково, без загрузки файла целиком в память.

## Готовые сборки

| Платформа | Файл | Версия |
|---|---|---|
| Windows | [Tasker.exe](Tasker.exe) | 1.16.1 |
| Android | [Tasker.apk](Tasker.apk) | 1.9.4 |

> Для GitHub также можно прикрепить эти файлы к релизу (Releases) и указать
> прямые ссылки на них.

## Запуск

### Windows

- Готовый `Tasker.exe` — портативный, запускается без установки:
  двойной клик или `Tasker.bat`.
- Либо из исходников:

```bash
python server.py
```

Приложение откроет веб-интерфейс в браузере по адресу `http://127.0.0.1:8765/`.

База данных и вложения хранятся рядом с выбранным файлом базы
(`имя_файла.db` + папка `имя_файла_files`).

### Android

- Установите `Tasker.apk` (разрешите установку из неизвестных источников).
- Минимальная версия Android: **14 (API 34)**.

## Сборка

### Windows (`Tasker.exe`)

```bat
build_exe.bat
```

Скрипт создаёт виртуальное окружение в `%TEMP%`, ставит PyInstaller и paramiko
и собирает один самодостаточный файл `Tasker.exe`.

Требования: Python 3.10+.

### Android (`Tasker.apk`)

```bash
cd android
gradlew.bat assembleDebug          # Windows
# или ./gradlew assembleDebug       # macOS/Linux
```

APK появится в `android/app/build/outputs/apk/debug/app-debug.apk`.

Требования: JDK 17+, Android SDK (compileSdk 37).

## Тесты

```bash
# Python (Windows-часть)
python tests/run_all.py

# Android (unit-тесты)
cd android
gradlew.bat testDebugUnitTest
```

## Структура проекта

```text
tasker/
├── server.py            # точка входа Windows-версии
├── tasker/              # Python: HTTP API, БД, SFTP, настройки
├── web/                 # веб-интерфейс (HTML/CSS/JS)
├── android/             # Android-приложение (Kotlin/Compose)
├── shared/              # общая схема SQLite schema_v5.sql
├── tests/               # Python-тесты
├── docs/                # скриншоты
├── assets/              # иконка и метаданные Windows
├── build_exe.bat        # сборка Tasker.exe
├── Tasker.exe           # готовая сборка Windows
└── Tasker.apk           # готовая сборка Android
```

## Скриншоты

| Светлая тема | Тёмная тема |
|---|---|
| ![Светлая](docs/screenshot-light.png) | ![Тёмная](docs/screenshot-dark.png) |

| Календарь | Быстрая синхронизация |
|---|---|
| ![Календарь](docs/screenshot-calendar.png) | ![Синхронизация](docs/screenshot-quick-sync.png) |

| Настройки | Виджеты Android |
|---|---|
| ![Настройки](docs/screenshot-settings.png) | ![Виджеты](docs/screenshot-widgets.png) |

## Лицензия

Собственный проект. Перед публикацией укажите подходящую лицензию.

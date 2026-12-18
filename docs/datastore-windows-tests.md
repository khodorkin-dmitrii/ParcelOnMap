# DataStore: файловый тест на Windows

## Причина

Тест использовал Android-вариант `FileStorage` из DataStore 1.2.1 в обычной JVM. В этой реализации выбор атомарного перемещения зависит от `Build.VERSION.SDK_INT`. В mockable Android SDK локального unit test он равен нулю, поэтому вызывается `File.renameTo`, а не `Files.move(..., REPLACE_EXISTING)`. На Windows `renameTo` не заменяет уже существующий preferences-файл.

В результате восстановление повреждённого файла заканчивалось `CorruptionException` с вложенной ошибкой переименования `.tmp`. Сообщение библиотеки о нескольких экземплярах DataStore было общим текстом ошибки; тест создавал только один экземпляр.

## Исправление

- Только этот host-тест создаёт DataStore через официальный `OkioStorage(FileSystem.SYSTEM, PreferencesSerializer, ...)`, поддерживающий атомарную замену файла на JVM/Windows.
- Временный файл остаётся настоящим файлом на диске, а байты `0xff` действительно вызывают ошибку чтения protobuf. Используется прежний `appSettingsCorruptionHandler`, без подмены ошибок или ОС и без fake-хранилища.
- Тест сначала читает пустые восстановленные preferences непосредственно из DataStore. Так fallback репозитория после IOException не может замаскировать неудачное восстановление.
- Затем проверяются записи Dark и Light и чтение сохранённого значения непосредственно из файла через тот же `PreferencesSerializer`.
- `backgroundScope` по-прежнему управляется `runTest` и отменяется в конце теста. Ничего не отключалось, ошибок и предупреждений не подавлялось.
- В Version Catalog добавлен alias `datastore-core-okio` той же версии 1.2.1, а в app — только `testImplementation`. Артефакт уже присутствовал транзитивно; runtime-хранилище Android-приложения и версии зависимостей не менялись.

## Верификация

Все пять тестов `AppSettingsRepositoryTest` сначала выполнены изолированно. Затем запущен полный принудительный прогон:

```powershell
.\gradlew.bat --gradle-user-home .gradle test connectedCheck assembleDebug assembleRelease lint lintRelease --rerun-tasks --continue --console plain
```

Выполнены заново все 25 unit tests: app — 20, ui — 3, data — 2. Единственный инструментальный тест `ExampleInstrumentedTest` выполнен на подключённом SM-S918B / Android 17. Ошибок, падений и пропусков тестов нет. В библиотечных модулях инструментальных тестов пока нет; `connectedCheck` не отключался. Задач release unit tests текущая конфигурация не регистрирует.

Весь запуск завершился `BUILD SUCCESSFUL`: 402 задачи выполнены заново. Сборки debug/release всех модулей и Lint обоих вариантов прошли; существующие предупреждения не подавлялись.

Лог полного запуска: `build/full-verification-before-push.log`. Unit-test отчёты: `<module>/build/reports/tests/testDebugUnitTest/index.html`. Отчёт проверки на устройстве: `app/build/reports/androidTests/connected/debug/index.html`.

## Источники

- [Официальный Storage-overload PreferenceDataStoreFactory](https://developer.android.com/reference/androidx/datastore/preferences/core/PreferenceDataStoreFactory).
- [Исходники используемого datastore-core-android 1.2.1](https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-core-android/1.2.1/datastore-core-android-1.2.1-sources.jar), файл `androidMain/androidx/datastore/core/FileMoves.android.kt`.
- [Исходники используемого datastore-core-okio-jvm 1.2.1](https://dl.google.com/dl/android/maven2/androidx/datastore/datastore-core-okio-jvm/1.2.1/datastore-core-okio-jvm-1.2.1-sources.jar), `OkioStorage.kt`.

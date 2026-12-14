# Аудит инженерного качества Parcel On Map

Дата: **20 ноября 2026**, Europe/Budapest. Проверен commit `ffb842b3cb0067e7feb758e5626a466982442872`, ветка `master`.

Результат — только отчёт. Исходники, зависимости, конфигурация приложения, инструкции и skills не изменялись. Коммиты и публикация не выполнялись. Перед аудитом рабочее дерево было чистым.

## 1. Краткая оценка

Для небольшого портфолио-прототипа структура разумная: три модуля, явные UI-модели, ViewModel, lifecycle-aware сбор состояния, транзакционная запись Room, типизированная навигация. Оснований добавлять новые слои, модули или менять DI нет.

Debug и release собираются. Все **4 существующих локальных теста** проходят; один из них — шаблонная проверка арифметики. Lint: **0 ошибок, 46 предупреждений**. Это подтверждает работоспособность сборки в данном окружении, но не корректность интерфейса и карт на устройстве.

Главное для следующих задач:

- **EA-001:** ошибки чтения/записи хранилища выходят из корутин без обработки; затронут и запуск приложения.
- **EA-002:** флаг восстановления камеры остаётся активным для следующих запусков replay и пропускает начальное движение камеры.
- **EA-003:** выбор темы представлен двумя вложенными интерактивными элементами вместо одного подписанного radio option.
- **EA-004:** у настроек и формы нет прокрутки; есть конкретный риск недоступности содержимого в коротком окне и с IME.
- **EA-005:** replay продолжает отсчёт вне видимого экрана; требуемое продуктовое поведение нужно определить.
- **EA-006:** настройки показывают версию `0.1.0`, хотя сборка имеет `versionName = 1.0`.

P0/P1-дефекты, подтверждённые ANR, утечки памяти, нарушения целостности транзакции и эксплуатируемые Intent-уязвимости не выявлены. Динамическая проверка этих свойств не проводилась.

## 2. Покрытие, контекст и применённые инструкции

### Назначение и фактические сценарии

Приложение визуализирует историю перемещения посылки на Google Maps. Фактический сценарий первого запуска: пустой список → Settings → Load sample data → список → карта → replay маршрута. Также доступны смена темы и экран добавления посылки. Сохранение новой посылки **явно является заглушкой**: экран предупреждает о разработке, кнопка показывает сообщение о нереализованной функции. Это ограничение прототипа, а не скрытая потеря данных.

Данные хранятся локально в Room. Импорт заменяет их семью демонстрационными посылками, всего 36 точками. Сети перевозчиков, авторизации и синхронизации нет. Сетевой доступ использует Maps SDK. Нет собственной камеры, аудио, WorkManager, сервисов фонового отслеживания, native-render loop или ручного управления GPU-ресурсами.

### Структура и потоки данных

| Часть | Реализация и ответственность |
| --- | --- |
| `:app` | Activity/Application, Hilt, Navigation 3, Route-компоненты, ViewModel, DataStore настроек |
| `:data` | Модели, Room entities/DAO/database, repository, генератор sample data |
| `:ui` | Compose-экраны, тема, UI-модели, Google Maps Compose, построение полилинии и управление камерой |
| Посылки | Room Flow → `RoomParcelRepository` → ViewModel mapping → StateFlow → `collectAsStateWithLifecycle` → экран |
| Настройки | DataStore → repository → общая тема/SettingsViewModel; импорт → use case → repository → транзакция DAO |
| Replay | `ParcelMapViewModel` хранит фазу/индекс/progress; `ParcelRouteMap` строит путь и выполняет camera effects |
| Навигация | Serializable `NavKey`, `rememberNavBackStack`, saveable-state и ViewModelStore decorators |

Границы модулей соответствуют масштабу. Зависимость ViewModel от UI-моделей ожидаема для выбранной структуры. Расположение настроек в `:app` не требует отдельного модуля. Математика карты в одном файле ещё обозрима; выделение чистых функций имеет смысл при добавлении содержательных проверок, не ради нового архитектурного слоя.

### Версии и окружение

| Компонент | Проверенное значение |
| --- | --- |
| Android | `minSdk 24`, `compileSdk 36`, `targetSdk 36` |
| Gradle / AGP | `9.3.1` / `9.1.0` |
| Kotlin / Compose compiler plugin | `2.3.20` |
| JVM | Launcher JBR `21.0.9`, daemon criteria Java 21; bytecode target Java 11 |
| Compose BOM | `2026.03.01` |
| Фактически разрешённые Compose артефакты | UI и Runtime `1.11.2`, Foundation `1.10.6`, Material3 `1.4.0` |
| Navigation 3 / Lifecycle | `1.1.7` / `2.10.0` |
| Maps Compose / Maps SDK / Maps Utils | `8.2.2` / `20.0.0` / `4.1.1` |
| Room / DataStore | `2.8.4` / `1.2.1` |
| Hilt / AndroidX Hilt Compose | `2.57.2` / `1.3.0` |
| Coroutines / Serialization core | `1.10.2` / `1.9.0` |

Версии Compose проверены графом `debugRuntimeClasspath`, а не выведены только из BOM: транзитивные требования поднимают часть артефактов. Само различие номеров не объявляется несовместимостью; обе сборки прошли. Строка Kotlin `2.2.21` в `gradlew --version` относится к встроенному Kotlin Gradle, не к компилятору приложения.

### Документация и расхождения

Прочитаны действующий корневой `AGENTS.md`, README, все Gradle-скрипты и version catalog, wrapper/JVM properties, manifests, backup XML, все Kotlin-файлы production и существующих тестов, относящиеся к ним ресурсы. Отдельных архитектурных заметок или установленного каталога аудитов не было; в `docs` находилась демонстрация.

README описывает mock repository, ручной контейнер и Navigation Compose. Фактически используются Room, Hilt и Navigation 3. Галочка «real data source» означает локальную БД, а не интеграцию с перевозчиком. В конце README также не закрыт блок кода local setup. Документация использована как контекст, не как доказательство поведения.

### Skills

Через Android CLI `1.1.16919734` выполнены `android skills list --long` и `android skills list --agent=codex --project=<корень проекта> --long`. Оба применённых skill присутствуют в доступном Codex каталоге проекта `.agents/skills`.

| Skill | Применение |
| --- | --- |
| `jetpack-compose-performance`, metadata `2026-11-10` | Прочитан `SKILL.md`; проверены state, layouts, lazy list, animation, effects, allocations и drawing. Прочитаны `references/state-and-stability.md`, `layouts.md`, `lazy-layouts.md`, `animation.md`, `effects-and-threading.md`, `graphics-performance.md` |
| `adaptive`, metadata `2026-11-14` | Прочитан `SKILL.md`; проверены размерные предположения, прокрутка, ввод, сохранение состояния и Nav3. Прочитан `references/android/guide/navigation/navigation-3/save-state.md` |
| `android-cli` | Использован для работы с каталогом, без запуска приложения/устройств |

References находятся внутри соответствующих установленных skills. Custom modifiers/`Modifier.composed`, AGSL и самостоятельных draw loops в приложении нет; рекомендации о миграции на `Modifier.Node` не применялись. Multi-pane Scenes, desktop shortcuts и tabletop не являются требованиями проекта: связанные рецепты не применялись.

В официальном каталоге найдены **`anr-audit-and-fix`**, **`android-intent-security`**, **`android-permissions-security`**, **`r8-analyzer`**, **`testing-setup`**, но среди доступных установленных skills Codex их нет. Они **не установлены и не считаются применёнными**; соответствующие области проверены по исходникам и официальной документации, ссылки приведены ниже.

Шаги skills, требующие миграций, изменений кода, screenshot tests и визуальных инструментов, не выполнялись по ограничениям задачи. Не рекомендуются `computedStateOf` из Compose 1.13 или keyed `SideEffect` из Compose 1.12 для текущих версий. Экспериментальные Grid/MediaQuery и обновления зависимостей не требуются для минимальных предлагаемых исправлений.

## 3. Находки по приоритету

Классификация и приоритет независимы. **Подтверждённый дефект** следует из пути выполнения/контракта API либо проверки; это не обязательно воспроизведённое на устройстве падение. **Потенциальный риск** имеет основание в коде, но его пользовательское проявление требует уточнения или динамической проверки. P2 — обычная значимая задача, P3 — небольшое последствие/низкая срочность для этого прототипа.

### EA-001 — Ошибки хранилища не превращаются в управляемое состояние

- **Класс / категория / приоритет:** подтверждённый дефект; надёжность и ошибки корутин; **P2**.
- **Места:** [AppSettingsRepository.kt:14–20](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/data/settings/AppSettingsRepository.kt:14), `themeMode`/`setThemeMode`; [MainActivity.kt:23–33](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/MainActivity.kt:23), `onCreate`; [SettingsViewModel.kt:31–49](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/settings/SettingsViewModel.kt:31); [ParcelListViewModel.kt:26–37](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/list/ParcelListViewModel.kt:26); [ParcelMapViewModel.kt:46–61](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/map/ParcelMapViewModel.kt:46).
- **Сценарий:** ошибка чтения preferences при запуске, ошибка записи при смене темы либо исключение Room при открытии списка/маршрута. Например, повреждённое хранилище или ошибка файловой системы. При обычной работе с исправными файлами проблема не обязана возникать.
- **Механизм:** DataStore Flow и `edit` передают ошибки вызывающему коду. На первом запуске `themeMode.first()` находится в `lifecycleScope.launch` без `try/catch`; значение, снимающее splash gate, назначается только после успеха. В других перечисленных местах ошибки также выходят из `launch`/sharing coroutine без восстановления. Проверка nullable parcel покрывает «нет записи», но не исключение источника. Это одна повторяющаяся причина, а не отдельная находка на каждый collector.
- **Последствия:** необработанное исключение с аварийным завершением вместо доступного сообщения/повтора. Если впоследствии добавить только глобальное подавление исключений, старт всё равно останется без значения темы и с удержанием splash. ANR этим не доказан: ожидание `first()` приостанавливает корутину.
- **Минимальное исправление:** обработать ожидаемые I/O-ошибки preferences с безопасным значением темы и завершением стартового ожидания; отдельно определить восстановление при corruption. Ошибки `edit` сообщать пользователю. Для наблюдения Room ввести явный error state и действие повтора, не выдавая сбой за пустую БД. Не поглощать `CancellationException` и не ловить все ошибки как штатные.
- **Основание:** [DataStore: обработка чтения и записи](https://developer.android.com/codelabs/android-preferences-datastore), [обработка исключений и отмены в Android coroutines](https://developer.android.com/kotlin/coroutines/coroutines-best-practices). Performance skill `effects-and-threading.md` использован для оценки контекста исполнения, а не как утверждение о блокирующем I/O.
- **Подтверждение / ограничения:** статически прослежен весь путь от DataStore/DAO до владельцев coroutine scopes. Fault injection не выполнялась и новых тестов нет. В отдельной задаче полезно передать источники, выдающие ожидаемые исключения, и проверить доступное error/fallback-состояние и повтор.

### EA-002 — Resume-флаги камеры распространяются на следующие повторы маршрута

- **Класс / категория / приоритет:** подтверждённый дефект; состояние карты и ключи эффектов; **P2**.
- **Места:** [ParcelRouteMap.kt:69–75](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/parcel/map/ParcelRouteMap.kt:69), `shouldResumeReplayCameraOnStart`, `resumedReplaySegmentIndex`; [ParcelRouteMap.kt:134–175](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/parcel/map/ParcelRouteMap.kt:134), эффекты камеры; [ParcelMapViewModel.kt:94–125](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/map/ParcelMapViewModel.kt:94), `startRouteReplay`.
- **Сценарий:** запустить replay, пересоздать Activity во время `DrawingRoute` либо открыть Settings и вернуться, пока replay ещё идёт. После завершения запустить replay снова в той же композиции карты.
- **Механизм:** при восстановлении оба `remember(cameraPositionState)` захватывают состояние текущего replay. `shouldResumeReplayCameraOnStart` становится `true` и больше не сбрасывается. Следующий запуск переводит ViewModel в `MovingToStart`, но эффект безусловно выходит по старому флагу (строка 140). Аналогично сохранённый индекс может считаться resumed segment уже в новом replay.
- **Последствия:** повторный запуск не выполняет предусмотренный переход к началу; для совпавшего индекса меняется и задержка движения камеры. Полилиния при этом продолжает свой новый отсчёт. Это функциональное расхождение управления камерой, не утверждение о FPS.
- **Минимальное исправление:** сделать восстановление одноразовым для конкретного replay: потреблять/сбрасывать resume-маркеры после восстановления и при завершении. Если потребуется различать запуски, достаточно небольшого идентификатора replay; новая архитектурная подсистема не нужна. Не добавлять progress в ключ всех эффектов — это перезапустит camera animation каждый кадр.
- **Основание:** `jetpack-compose-performance/references/state-and-stability.md` и `effects-and-threading.md`; `adaptive` — сохранение состояния при пересоздании.
- **Подтверждение / ограничения:** дефект следует из неизменяемого `remember` и ветки `return`; визуальный эффект не воспроизводился. Последующая проверка: «пересоздание во время replay → завершение → новый replay», отдельно для восстановления на сегментах 0 и 1. Автоматизация и запуск устройства в этом аудите запрещены.

### EA-003 — Подпись и состояние выбора темы находятся на разных интерактивных узлах

- **Класс / категория / приоритет:** подтверждённый дефект semantics по исходникам; доступность; **P2**.
- **Места:** [SettingsScreen.kt:136–157](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/settings/SettingsScreen.kt:136), группа; [SettingsScreen.kt:189–207](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/settings/SettingsScreen.kt:189), `ThemeModeOption`.
- **Сценарий:** выбор темы при навигации по accessibility-элементам или клавиатурному фокусу.
- **Механизм:** родительская `Column.clickable` содержит отдельный `RadioButton(onClick = onClick)` и соседний `Text`. RadioButton — самостоятельный интерактивный semantic node, который родительский clickable не объединяет с собой. Подпись находится у родителя, selected/role — у вложенного radio. Нет `selectableGroup`; контейнер варианта не объявляет `selected` и `Role.RadioButton`.
- **Последствия:** один логический вариант имеет два действия/фокусируемых элемента; radio не получает текстовую подпись от соседнего Text через общий единый узел. Точное озвучивание зависит от версии accessibility service и здесь не утверждается.
- **Минимальное исправление:** группе — `selectableGroup()`, контейнеру варианта — `selectable(selected, role = Role.RadioButton, onClick)`, внутреннему RadioButton — `onClick = null`. Сохранить существующую подпись.
- **Основание:** [официальный Compose RadioButton](https://developer.android.com/develop/ui/compose/components/radio-button), [правила объединения semantics](https://developer.android.com/develop/ui/compose/accessibility/merging-clearing). Отдельный accessibility skill не применялся.
- **Подтверждение / ограничения:** проверена структура production-компонента и контракт слияния интерактивных узлов. Semantics dump/TalkBack/клавиатурный прогон не запускались; ими следует подтвердить одно действие с подписью, ролью и выбранным состоянием после исправления.

### EA-004 — Контент настроек и формы не имеет пути прокрутки

- **Класс / категория / приоритет:** потенциальный риск; адаптивность и ввод; **P2**.
- **Места:** [SettingsScreen.kt:65–82](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/settings/SettingsScreen.kt:65), `SettingsScreen`; [CreateParcelScreen.kt:53–80](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/parcel/create/CreateParcelScreen.kt:53), `CreateParcelScreen`.
- **Сценарий:** landscape, короткое multi-window окно, крупный системный шрифт; для формы — открытая экранная клавиатура.
- **Механизм:** несколько вертикальных секций находятся в обычной Column без `verticalScroll`/lazy container. У формы есть верхний inset от Scaffold, но нет отдельной IME-обработки или прокрутки к нижним действиям. Когда суммарная высота контента превосходит доступную, пользователь не может прокрутить его обычным способом.
- **Последствия:** потенциальная недоступность импорта, информации о приложении либо кнопки/сообщения формы. Фактическое обрезание на конкретном размере окна не заявляется: визуальных измерений не было.
- **Минимальное исправление:** для небольшого фиксированного содержимого достаточно `verticalScroll(rememberScrollState())`; для формы проверить и добавить соответствующую IME-обработку с корректным потреблением insets. Grid, multi-pane и обновление Compose для этого не нужны.
- **Основание:** `adaptive/SKILL.md`, разделы размеров/сохранения scroll state; [Compose window insets](https://developer.android.com/develop/ui/compose/system/insets-ui).
- **Подтверждение / ограничения:** отсутствие механизма прокрутки подтверждено кодом; пользовательское проявление требует отдельной проверки короткого окна, увеличенного шрифта и IME. В этом аудите она не выполнялась.

### EA-005 — Replay продолжает отсчёт вне видимой карты

- **Класс / категория / приоритет:** потенциальный риск; lifecycle и согласованность анимации; **P3**.
- **Места:** [ParcelMapViewModel.kt:99–150](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/map/ParcelMapViewModel.kt:99), `routeReplayJob`/`runRouteSegment`; [AppNavHost.kt:44–50](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/navigation/AppNavHost.kt:44), переход в Settings; [ParcelMapRoute.kt:20](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/map/ParcelMapRoute.kt:20).
- **Сценарий:** открыть Settings или свернуть приложение на время длиннее оставшейся анимации и вернуться.
- **Механизм:** job живёт в `viewModelScope`, а ViewModel карты остаётся в back stack. Ни уход карты с экрана, ни STOP Activity не отменяют этот scope. `collectAsStateWithLifecycle` останавливает UI collector, но не независимую job с `delay(16)` и `System.nanoTime`. Replay может завершиться без наблюдения пользователем; после длительной приостановки процесса реальное время также продвигает progress.
- **Последствия:** пропущенная часть/весь показ маршрута и ненужные обновления состояния невидимого экрана. Это не утечка: удаление NavEntry очищает ViewModel и отменяет scope. Фоновое потребление CPU не измерялось.
- **Минимальное исправление:** сначала определить ожидание. Для визуального replay разумно приостанавливать либо завершать его при потере видимости, сохраняя согласованное состояние камеры. Если продолжение в фоне задумано, зафиксировать это и проверить возврат; одно это поведение не требует фонового сервиса.
- **Основание:** `jetpack-compose-performance/references/effects-and-threading.md`, [различия ViewModelScope и lifecycle-aware collection](https://developer.android.com/topic/libraries/architecture/coroutines).
- **Подтверждение / ограничения:** время жизни job установлено по коду; UX-контракт в README не определён, поэтому это риск, а не доказанное нарушение требования. Подтверждать отдельно сценариями Home/возврат и Settings/возврат.

### EA-006 — В настройках отображается другая версия приложения

- **Класс / категория / приоритет:** подтверждённый дефект; достоверность информации; **P3**.
- **Места:** [strings.xml:26](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/res/values/strings.xml:26), `app_version_value`; [SettingsScreen.kt:181–183](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/settings/SettingsScreen.kt:181), `AppInfo`; [app/build.gradle.kts:27](D:/Work/PortfolioPetProjects/ParcelOnMap/app/build.gradle.kts:27), `versionName`.
- **Сценарий / механизм:** при открытии Settings UI читает постоянную строку `0.1.0`; пакет собирается с `1.0`. Это подтверждено и `app/build/outputs/apk/release/output-metadata.json`.
- **Последствия:** пользователь/ревьюер получает неверную информацию о сборке.
- **Минимальное исправление:** передавать version name из app-слоя в UI, используя информацию о пакете или генерируемое значение; оставить один источник истины.
- **Основание:** прямое сравнение production-кода, build config и выходных metadata; skill/reference не требуется.
- **Подтверждение / ограничения:** статически и артефактом сборки; установка APK для такого сравнения не нужна.

## 4. Необязательные улучшения

Эти пункты не означают доказанного падения, jank или необходимости крупного рефакторинга.

### EI-001 — Содержательные проверки replay и отказов источников

- **Класс / категория / приоритет:** необязательное улучшение; тестируемость; **P2** после согласования исправлений EA-001/EA-002.
- **Места:** [ParcelMapViewModelTest.kt:23–49](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/test/java/com/yavin/parcelonmap/presentation/map/ParcelMapViewModelTest.kt:23), единственный тест map state; [ParcelMapViewModel.kt:129–150](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/map/ParcelMapViewModel.kt:129), реальные часы; [ParcelDao.kt:33–41](D:/Work/PortfolioPetProjects/ParcelOnMap/data/src/main/java/com/yavin/parcelonmap/data/local/ParcelDao.kt:33), транзакционная замена.
- **Сценарий / основание:** текущие тесты не проверяют повторный replay, восстановление, исключения источников и атомарность замены. `System.nanoTime` не следует виртуальному времени coroutine test scheduler, поэтому одним `advanceTimeBy` нельзя детерминированно моделировать progress. Успех четырёх имеющихся тестов этих свойств не доказывает.
- **Польза / минимальное изменение:** проверять наблюдаемое поведение отказов/повтора и переходы replay, с минимальным управляемым источником времени при необходимости. Позже отдельно проверить сохранение БД/транзакцию на подходящей инфраструктуре. Не увеличивать покрытие тестами копирования полей ради числа строк.
- **Основание:** [Android testing strategies](https://developer.android.com/training/testing/fundamentals/strategies); `testing-setup` не установлен и не применён.
- **Проверка / ограничения:** выполнена инвентаризация всех существующих тестов; новые не создавались, DAO/device-тесты не запускались.

### EI-002 — Перенести декоративное смещение самолёта в layout phase

- **Класс / категория / приоритет:** необязательное улучшение; Compose performance; **P3**.
- **Место:** [ParcelMapScreen.kt:223–256](D:/Work/PortfolioPetProjects/ParcelOnMap/ui/src/main/java/com/yavin/parcelonmap/ui/parcel/map/ParcelMapScreen.kt:223), `AnimatedPlane`.
- **Сценарий / механизм:** во время replay `offsetX`/`offsetY` читаются при построении `.offset(x = offsetX, y = offsetY)`; частые анимационные изменения инвалидируют composition scope. Lint независимо выдал `UseOfNonLambdaOffsetOverload` на строке 256.
- **Польза / минимальное изменение:** использовать лямбда-перегрузку `offset { IntOffset(...) }`, вычисляя dp→px внутри placement scope. Это сокращает лишнюю работу, но по имеющимся данным не является причиной заметного торможения.
- **Основание:** `jetpack-compose-performance/references/animation.md`, `layouts.md`, `state-and-stability.md`.
- **Проверка / ограничения:** механизм и lint подтверждены; выигрыш по времени кадров неизвестен. Если он важен, отдельно измерить release frame timing/trace до и после. Измерений в этом аудите нет.

### EI-003 — Подготовить оптимизированный release перед распространением

- **Класс / категория / приоритет:** необязательное улучшение; сборка/R8; **P3**.
- **Места:** [app/build.gradle.kts:34–41](D:/Work/PortfolioPetProjects/ParcelOnMap/app/build.gradle.kts:34), `release`; [app/proguard-rules.pro](D:/Work/PortfolioPetProjects/ParcelOnMap/app/proguard-rules.pro).
- **Сценарий / основание:** release APK собирается с `isMinifyEnabled = false`. ProGuard-файл содержит только комментарии; заданные правила не делают оптимизацию активной. Это не мешает текущей сборке прототипа.
- **Польза / минимальное изменение:** перед распространением отдельно включить `isMinifyEnabled`/`isShrinkResources` для AGP 9.1, затем проверить оптимизированные сценарии и consumer rules библиотек. Не добавлять широкие `-keep` для всех пакетов превентивно. Новый `optimization` DSL из документации для AGP ≥9.3 здесь не подходит.
- **Основание:** prerequisites performance skill; [официальное включение R8, раздел legacy DSL](https://developer.android.com/topic/performance/app-optimization/enable-app-optimization). `r8-analyzer` не применён.
- **Проверка / ограничения:** успешен текущий unsigned release без minification. Оптимизированная сборка не проверялась, поскольку её включение изменило бы конфигурацию. Приложение имеет библиотечные baseline profile artifacts; отсутствие собственного профиля само по себе не дефект.

### EI-004 — Сохранять черновик формы при восстановлении процесса

- **Класс / категория / приоритет:** необязательное улучшение; состояние UI; **P3**, до завершения функции сохранения.
- **Место:** [CreateParcelViewModel.kt:13–26](D:/Work/PortfolioPetProjects/ParcelOnMap/app/src/main/java/com/yavin/parcelonmap/presentation/create/CreateParcelViewModel.kt:13), `_uiState`.
- **Сценарий / механизм:** ввод tracking number → уход в фон → уничтожение процесса системой → восстановление back stack. Nav3 восстановит экран, но новый ViewModel создаст пустую `CreateParcelUiState`: `SavedStateHandle`/другого сохранения ввода нет.
- **Польза / минимальное изменение:** при доведении формы сохранять только небольшой черновик через `SavedStateHandle` либо saveable UI state; не помещать туда Room-модели и весь маршрут. Обычный поворот ViewModel уже переживает, это не приравнивается к process death.
- **Основание:** `adaptive`, раздел 6, [Save UI states](https://developer.android.com/topic/libraries/architecture/saving-states).
- **Проверка / ограничения:** вывод из способа инициализации состояния. Process recreation не выполнялась; экран пока явно обозначен заглушкой, поэтому срочного дефекта готового сценария сохранения не заявляется.

### EI-005 — Актуализировать README для запуска и ревью

- **Класс / категория / приоритет:** необязательное улучшение; сопровождаемость; **P3**.
- **Место:** [README.md](D:/Work/PortfolioPetProjects/ParcelOnMap/README.md), разделы Current functionality, Project structure, Architecture, How to run.
- **Сценарий / механизм:** новый разработчик читает про manual DI/mock repository и не получает полный актуальный контекст Room/Hilt/Nav3; незакрытый code fence портит завершение инструкции.
- **Польза / минимальное изменение:** описать реальный первый запуск через импорт, ограничения заглушки добавления, закрыть code fence и привести стек в соответствие коду. Не обещать реальную доставочную интеграцию.
- **Основание:** прямое сопоставление README и реализации; skill/reference не требуется.
- **Проверка / ограничения:** расхождения подтверждены чтением; документация не редактировалась.

## 5. Выполненные проверки и результаты

### Сборка и статические проверки

Выполнен один общий запуск:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleRelease :app:testDebugUnitTest :data:testDebugUnitTest :ui:testDebugUnitTest :app:lintDebug :data:lintDebug :ui:lintDebug --console=plain
```

**BUILD SUCCESSFUL**, 1 мин 44 с, 283 задачи (273 выполнены, 10 up-to-date).

| Проверка | Результат |
| --- | --- |
| `:app:assembleDebug` | Успех, `app/build/outputs/apk/debug/app-debug.apk` |
| `:app:assembleRelease` | Успех, `app/build/outputs/apk/release/app-release-unsigned.apk`; подпись release не настроена, это ожидаемо для локального прототипа |
| `:app:testDebugUnitTest` | 2 теста, 0 failures/errors/skipped |
| `:data:testDebugUnitTest` | 2 теста, 0 failures/errors/skipped |
| `:ui:testDebugUnitTest` | `NO-SOURCE`, тестов нет; это не «прошедшие UI-тесты» |
| `:app:lintDebug` | 0 ошибок, 43 warnings |
| `:data:lintDebug` | 0 ошибок, 0 warnings |
| `:ui:lintDebug` | 0 ошибок, 3 warnings |
| Release lint vital | Задачи завершились успешно в составе release-сборки; полный `lintRelease` отдельно не запускался |

Отчёты находятся в `<module>/build/reports/lint-results-debug.{html,xml}`, результаты тестов — в `app`/`data` `build/test-results/testDebugUnitTest/TEST-*.xml`. Это временные build artifacts, не добавленные в Git.

Из 46 lint warnings:

- 29 — уведомления о более новых версиях plugins/dependencies (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`). Не преобразованы в требования обновить все библиотеки.
- 1 — `OldTargetApi`. Сам по себе `targetSdk 36` не признан дефектом этого прототипа; политика будущей публикации не проверялась.
- 7 — длинные vector paths: 6 в launcher assets, 1 в `plane.xml`; ещё 1 `VectorRaster` на размер самолёта `950×305dp`. Это статические индикаторы сложности, не доказательство торможения. При последующей работе с графикой можно упростить path после сравнения с оригиналом; добавление image-loading библиотеки для этих XML не требуется.
- 7 — неиспользуемые ресурсы; косметическая уборка не входит в важные находки.
- 1 — `UseOfNonLambdaOffsetOverload`, подробно EI-002.

Компилятор/Gradle также предупредили об opt-out `android.builtInKotlin=false`, `android.newDsl=false` и старом способе применения Kotlin plugin; часть опций удалят в AGP 10. С текущим AGP 9.1 сборка работает, миграция в этом аудите не требовалась. Есть deprecation warnings установки цветов system bars (`Theme.kt:57–58`), предупреждения kapt о нераспознанных опциях и невозможности strip двух библиотечных `.so`. Они не остановили сборку; причина strip и вид system bars на устройстве не исследованы и дефектом автоматически не объявляются.

Дополнительно выполнены:

```powershell
.\gradlew.bat :app:dependencies --configuration debugRuntimeClasspath --console=plain
.\gradlew.bat --version
```

Граф зависимостей прочитан из временного файла вне исходников. Проверены фактически разрешённые версии, JDK, wrapper checksum и отсутствие динамических `+`/SNAPSHOT версий в собственной конфигурации. Это не cold-cache и не герметичная CI-сборка.

### Хранилище, конкурентность и ANR

- `ParcelDao.replaceParcels` помечен `@Transaction`: удаление старых данных и вставки входят в одну транзакцию. Есть FK cascade и индекс `parcelId`. Конкретного нарушения атомарности по коду не обнаружено.
- Сгенерированный `ParcelDao_Impl.java` проверен: используется `performInTransactionSuspending`, записи через `performSuspending`, наблюдение через Room `createFlow`. Вызов suspend DAO из `viewModelScope` не объявлялся блокирующим SQL на main thread. См. [официальные async Room queries](https://developer.android.com/training/data-storage/room/async-queries).
- DataStore — singleton, создаётся стандартным `preferencesDataStore` с application context. Явных двойных экземпляров для одного файла нет.
- В собственном production-коде не найдены `runBlocking`, `Thread.sleep`, `GlobalScope`, ручные locks, blocking HTTP или ожидание Future на main thread. Sample factory создаёт лишь 7 посылок/36 точек; оснований заявлять здесь ANR из-за маппинга нет. Оценка ANR опирается на [официальные причины ANR](https://developer.android.com/topic/performance/issues/anr); отсутствие динамических измерений не доказывает отсутствие всех ANR.
- В импорте `runCatching` охватывает и отмену, но вызывающая ViewModel здесь — единственный scope, отменяемый при её очистке; отдельного подтверждённого пользовательского дефекта только по этому паттерну не заявляется. При исправлении ошибок сохранять cancellation semantics.

### Compose, карты и ресурсы

- Состояние экранов hoisted во ViewModel; список имеет loading/empty, карта — fallback для отсутствующего parcel/points. Ошибки источников отдельно разобраны в EA-001.
- `LazyColumn` использует стабильный String key `id`. Все элементы одного типа: default `contentType = null` оставляет их совместимыми для reuse. Поэтому отсутствие явного `contentType` не объявлено производительным дефектом, несмотря на общий жёсткий checklist skill. Не предлагается заменять lazy list обычной Column: БД допускает рост набора, а не только текущие sample records.
- Никаких массовых `@Stable`/`@Immutable`, immutable-коллекций и `derivedStateOf` «для оптимизации» не рекомендуется: конкретного основания нет.
- Координаты и route path уже кешируются. Обновление polyline при изменении progress требует обновления Maps SDK; переносить это механически в Compose `graphicsLayer` нельзя.
- `MarkerState` создаётся в marker loop на рекомпозиции. Это потенциальная точка сокращения аллокаций, но размеры маршрута малы и state не используется снаружи. Проверен [Marker.kt именно Maps Compose 8.2.2](https://github.com/googlemaps/android-maps-compose/blob/v8.2.2/maps-compose/src/main/java/com/google/maps/android/compose/Marker.kt): позиции обновляются отдельно. Не заявляется, что такой код непременно пересоздаёт native marker или ломает его положение.
- `rememberCameraPositionState` в [исходниках версии 8.2.2](https://github.com/googlemaps/android-maps-compose/blob/v8.2.2/maps-compose/src/main/java/com/google/maps/android/compose/CameraPositionState.kt) уже использует `rememberSaveable`. Поэтому отсутствие `SavedStateHandle` у camera copy во ViewModel не признано доказательством потери камеры при process death.
- Listener lifecycle/MapView обслуживается Maps Compose; собственного `MapView`, регистрируемых receivers, player/recorder и файловых дескрипторов с явным закрытием нет. Утечки по этому основанию не найдены, heap dump не снимался.
- Начальная камера ориентируется на последнюю точку и расстояние последнего сегмента, не на bounding box всей истории. Для просмотра последней позиции это допустимо; требование всегда помещать весь маршрут в окно не зафиксировано. README «camera fitting improved» не заменяет такой спецификации.

### Permissions, Intents, ключи и конфигурация

Проверены не только исходные, но и merged manifests debug/release:

- Интернет и состояние сети добавлены зависимостями; runtime location/camera/audio permissions нет. Карта показывает маршрут посылки, не геолокацию пользователя: location permission не требуется.
- Собственная `MainActivity` exported как launcher, без разбора входных extras/URI и без перенаправления вложенных Intent. Других собственных экспортируемых компонентов нет.
- Release `androidx.startup.InitializationProvider`, `GoogleApiActivity`, Room invalidation service — не экспортируются. ProfileInstallReceiver экспортируется с системным `android.permission.DUMP`; это не общедоступный receiver приложения. Сгенерированное dynamic-receiver permission имеет уровень `signature`.
- Debug дополнительно содержит экспортируемые tooling activities; в release их нет. Debug manifest имеет `debuggable=true`, release — false по умолчанию.
- В собственном коде нет входных URI, файлового импорта из произвольных путей, пересылки Intent, чувствительных логов или сохранения токенов. По проверенной поверхности Intent redirection не выявлен. Основание: [Android permissions](https://developer.android.com/guide/topics/permissions/overview), [Intent redirection](https://developer.android.com/privacy-and-security/risks/intent-redirection).
- Maps key читается из игнорируемого `local.properties`; файл не tracked. В текущем окружении ключ непустой, значение не выводилось. Ключ Android Maps ожидаемо попадает в manifest/APK и не является серверным секретом. Ограничения ключа по package/signing certificate/API в Google Cloud **не проверены**: доступа к cloud config не было. Наличие или отсутствие этих ограничений не объявляется установленным фактом.
- `allowBackup=true`, backup/extraction XML шаблонные, без собственных исключений. При нынешних sample data это не подтверждённая утечка. Политику резервирования стоит определить, когда появятся реальные чувствительные данные.

## 6. Непроверенные области и ограничения

1. Не запускались приложение, emulator/device, instrumentation/UI automation, Preview, screenshot tests, profiler и benchmarks. Нет выводов о фактическом контрасте, clipping текста, корректности каждого размера окна, TalkBack output, задержках камеры и FPS.
2. Сетевые отказы Google Maps, invalid/restricted API key, скорость первого map load, жесты камеры и восстановление MapView не воспроизводились. Сами tiles не проверены. Ограничения cloud key и подписи релиза — вне доступного контекста.
3. Не моделировались corruption/ошибки диска, process death и миграция БД. Schema сейчас v1, `exportSchema=false`, миграций нет; это не доказывает дефект первой версии, но усложнит проверку будущей миграции. История реальных пользовательских БД не предоставлена.
4. Исполнены существующие debug unit-тесты и debug lint; release unit tests/full release lint отдельно не выполнялись. Release assemble включает lint vital. Подпись и установка release не проверены.
5. Разрешённые проверки прошли в настроенной Windows-среде с локальным SDK/ключом и существующим Gradle cache. Не проверены clean machine, Linux CI, dependency verification/locking и воспроизводимость APK побитно.
6. Не проводились полный аудит кода внешних SDK, reverse engineering APK и отдельное лицензирование bundled skills/dependencies. Отсутствие находки не является сертификатом безопасности.
7. Успешные команды сборки/тестов не повторялись. Новые тесты и исправления не создавались. Разовые ошибки вспомогательного чтения результатов (кодировка консоли и различающийся TEMP sandbox) исправлены повторным чтением, а не перезапуском успешной сборки.

## 7. Предлагаемая последовательность следующих действий

1. Отдельной небольшой задачей обработать ошибки запуска/настроек и наблюдения Room (EA-001), согласовав fallback/error/retry. Проверить их поведенческими локальными тестами с ошибками источника.
2. Исправить одноразовость восстановления камеры (EA-002) и определить поведение replay вне экрана (EA-005); добавить содержательные проверки переходов/времени, затем отдельно проверить возврат/пересоздание на устройстве.
3. Объединить semantics вариантов темы (EA-003); проверить доступность действий в коротком окне и IME и при необходимости добавить прокрутку (EA-004).
4. Исправить источник версии в Settings (EA-006), затем актуализировать README (EI-005). Черновик формы сохранять в рамках доведения функции добавления (EI-004).
5. Перед распространением подготовить и проверить оптимизированный release (EI-003). Производительность измерять отдельно в release; начать с дешёвого исправления offset (EI-002), а усложнение caching/marker code и assets обосновывать результатами измерений.

Ни один из этих шагов в рамках аудита не выполнен.

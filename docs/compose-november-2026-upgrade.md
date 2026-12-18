# Обновление Compose November 2026

Последующая миграция на встроенный Kotlin и новый AGP DSL описана в [отдельном отчёте](builtin-kotlin-migration.md). Она заменяет приведённое ниже решение временно сохранить legacy DSL и Hilt 2.57.2; остальные сведения этого отчёта относятся к этапу обновления Compose.

Проверено 18 декабря 2026 года. Использован stable patch исходного November Release: BOM `2026.12.00` с Compose `1.13.1` и Material 3 `1.5.0`. Версии отдельных Compose-библиотек не закреплены вручную.

## Зависимости и инструменты

| Компонент | Previous version → New version |
| --- | --- |
| Compose BOM | 2026.03.01 → 2026.12.00 |
| UI, ui-graphics, tooling, tooling-preview, ui-test-junit4, ui-test-manifest | 1.10.6 → 1.13.1, через BOM |
| Runtime, Foundation, Foundation Layout, Animation (транзитивные) | 1.10.6 → 1.13.1, через BOM |
| Material 3 | 1.4.0 → 1.5.0, через BOM |
| material-icons-core | 1.7.8 → 1.7.8, через BOM |
| Kotlin, Compose Compiler, kapt, Serialization plugin | 2.3.20 → 2.4.21 |
| kotlin-metadata-jvm для kapt | 2.3.20 → 2.4.21; также подключён в `:data` |
| Android Gradle Plugin | 9.1.0 → 9.3.3 |
| Gradle Wrapper | 9.3.1 → 9.5.0; обновлён официальный SHA-256 |
| compileSdk всех модулей | 36 → 37.1 |
| minSdk / targetSdk | 24 / 36 → без изменений |
| JDK daemon / JVM bytecode target | 21 / 11 → без изменений |

Сохранены Version Catalog и существующие плагины. Три Android-модуля: `:app`, `:ui`, `:data`. Отдельных build-logic, convention plugins, KSP, Kotlin Multiplatform и Compose Multiplatform нет. Room и Hilt используют kapt. Foojay resolver `1.0.0` сохранён.

Не обновлялись независимые библиотеки: Core KTX `1.18.0`, Splashscreen `1.0.1`, Activity Compose `1.13.0`, Lifecycle `2.10.0`, Navigation 3 `1.1.7`, DataStore `1.2.1`, Room `2.8.4`, Hilt `2.57.2`, AndroidX Hilt `1.3.0`, Maps Compose `8.2.2`, Play Services Maps `20.0.0`, Maps Utils `4.1.1`, Serialization Core `1.9.0`, Coroutines Test `1.10.2`, desugar JDK libs `2.1.5`, JUnit `4.13.2`, AndroidX JUnit `1.3.0`, Espresso `3.7.0`.

## Совместимость и миграции

- SDK 37.1 требует AGP ≥9.3.1; выбран последний опубликованный stable patch ветки 9.3 — `9.3.3`. Для AGP 9.3 требуется Gradle ≥9.5.0. Kotlin обновлён до `2.4.21` для этой ветки инструментов; Compose Compiler использует тот же `version.ref = "kotlin"`. Таблица Kotlin перечисляет AGP до 9.3.1 для KGP 2.4.20–2.4.21; более новый AGP patch 9.3.3 дополнительно проверяется сборкой проекта.
- SDK `platforms/android-37.1` установлен локально. Minor SDK задан через `compileSdk { version = release(37) { minorApiLevel = 1 } }` во всех модулях.
- Сборка обнаружила, что Room compiler читает Kotlin Metadata 2.4 старой библиотекой, поддерживающей максимум 2.3. В `data/build.gradle.kts` добавлен `add("kapt", libs.kotlin.metadata.jvm)`, аналогично существующему решению в `:app`. Room, Hilt и механизм генерации кода сохранены.
- В `CreateParcelScreen.kt` и `RouteBuilderScreen.kt` используются value-based `OutlinedTextField` Material 3: в 1.5.0 они ещё не deprecated. Состояние ввода и callbacks сохранены. `BasicTextField`, `VisualTransformation`, Material 2 widgets, Slider/RangeSlider, ConstraintLayout, MotionLayout, `LazyLayoutCacheWindow` и `onFocusedBoundsChanged` в исходниках отсутствуют. Material icons не являются Material 2 widgets.
- Существующие `AnimatedVisibility`, `Crossfade`, infinite transition, `graphicsLayer`, Canvas, Marker и Polyline не требуют изменения вызовов. Новые эффекты и layout API не внедрялись.

## Предупреждения и потенциальные регрессии

- Сохранены существующие `android.builtInKotlin=false`, `android.newDsl=false` и внешний `kotlin-android`: они deprecated и потребуют отдельной миграции до AGP 10 вместе с kapt/Hilt и legacy variant API. Предупреждения не подавлены.
- В `ui/.../theme/Theme.kt` deprecated `Window.statusBarColor` и `Window.navigationBarColor`. Переход на edge-to-edge следует выполнять отдельной задачей с проверкой поведения системных панелей.
- Compose 1.13 включает стандартные системные звуки для `clickable` и построенных на нём компонентов. Это затрагивает `ParcelListItem` в `ParcelListScreen.kt`, кнопки и переключатели; ручного воспроизведения звуков в проекте нет, двойной звук из исходников не ожидается. Настройки звука Android учитываются библиотекой.
- Обновление включает изменения отрисовки border, кэша векторных иконок и lazy-prefetch. Визуальные и device-тесты не выполнялись по условиям задачи; изменения поведения библиотеки на устройстве остаются областью последующей ручной проверки.
- Неиспользуемые теперь `ExperimentalMaterial3Api` opt-in у экранов можно удалить отдельной небольшой чисткой; это не требуется для сборки.

## Результаты проверок

Выполнено с JDK 21, Gradle user home `.gradle`:

```powershell
.\gradlew.bat --gradle-user-home .gradle assembleDebug assembleRelease test lint :app:assembleDebugAndroidTest --warning-mode all --console plain
.\gradlew.bat --gradle-user-home .gradle lintRelease tasks --all --console plain
```

- Оба запуска завершились `BUILD SUCCESSFUL`: 331 и 89 задач соответственно. Созданы APK debug, release unsigned и debug Android test, а также AAR обоих library-модулей для debug/release.
- 25 unit tests пройдены: `:app` — 20, `:ui` — 3, `:data` — 2; ошибок, падений и пропусков нет. `tasks --all` регистрирует только `testDebugUnitTest` во всех трёх модулях; задача `test` выполнила весь доступный набор. Release unit-test задач в текущей конфигурации нет; настройки тестов не менялись.
- Android Lint debug/release всех модулей пройден без ошибок. Остаются warnings: `:app` — 41, `:ui` — 3, `:data` — 0 для каждого варианта. В app это уведомления о новых версиях, OldTargetApi, UnusedResources и VectorPath; в ui — UseOfNonLambdaOffsetOverload, VectorPath и VectorRaster. Уведомление о более свежем AGP 9.5.3 не требует расширять необходимое обновление ветки 9.3. Target SDK намеренно сохранён по условию задачи. Performance-предупреждение offset у самолёта не исправлялось в рамках обновления зависимостей.
- Проверены `debugRuntimeClasspath` и `releaseRuntimeClasspath` всех модулей, а также `debugAndroidTestRuntimeClasspath` приложения: неразрешённых зависимостей (`FAILED`) нет. Старые Compose-запросы Maps/Navigation выровнены BOM на 1.13.1; Material 3 разрешён в 1.5.0. Новые alpha/beta/RC зависимости не добавлялись.
- Проверки AAR metadata и duplicate classes прошли в процессе сборки. При упаковке есть предупреждение о невозможности strip `libandroidx.graphics.path.so` и `libdatastore_shared_counter.so`; библиотеки упакованы без strip, сборка успешна.
- `git diff --check` пройден. Визуальные тесты и запуск instrumentation tests на устройстве не выполнялись; APK тестов собран.

Локальные диагностические материалы находятся в игнорируемом `build/`: `compose-verification.log`, `compose-release-lint-tasks.log`, `compose-dependencies-debug.log`, `compose-dependencies-release-test.log`. HTML/XML unit-test и lint-отчёты — в `app/build/reports`, `ui/build/reports`, `data/build/reports`.

## Изменённые файлы

- `gradle/libs.versions.toml`: BOM, AGP, Kotlin.
- `gradle/wrapper/gradle-wrapper.properties`: Gradle и SHA-256.
- `app/build.gradle.kts`, `ui/build.gradle.kts`, `data/build.gradle.kts`: compileSdk 37.1; в data также исправлен classpath kapt.
- `docs/compose-november-2026-upgrade.md`: этот отчёт.

## Возможности дальнейшей модернизации — без внедрения

| Возможность | Конкретное применение и ограничения |
| --- | --- |
| Progressive Blur | `ParcelMapScreen.kt`, декоративный `RouteReplayDecorativeOverlay`: возможен мягкий край вместо drawable-градиента. Это изменение оформления; blur содержимого overlay не равнозначен размытию Google Map за ним. Сейчас практической необходимости нет. |
| Dialog / Popup background blur | `RouteBuilderScreen.kt`, диалог названия точки: отделить ввод от карты через DialogProperties. Нужен fallback при недоступном системном cross-window blur. Popup сейчас не используется. |
| PolygonShape / MorphPolygonShape | `RouteBuilderScreen.kt`, `Crosshair`: опциональный индикатор выбора точки. Маркеры `ParcelRouteMap.kt` создаются как BitmapDescriptor, поэтому Compose Shape нельзя напрямую передать Google Maps Marker. Приоритет низкий. |
| computedStateOf | В `ParcelRouteMap.kt` может быть полезен для будущих пороговых UI-индикаторов движения камеры. Сейчас `snapshotFlow` передаёт камеру наружу как side effect; заменять его вычисляемым состоянием нельзя. Прямые `isRunning`, `size` и `isEmpty()` оборачивать не нужно. |
| CapturedAnimatedVisibility | `ParcelMapScreen.kt`, `RouteReplayDecorativeOverlay`: возможен более дешёвый выход со снимком. Сейчас внутри выхода продолжает двигаться самолёт; замена заморозит его и изменит поведение. Оставить AnimatedVisibility, пока нужен живой контент. |
| DeferredTransition | `ParcelMapScreen.kt`, `AnimatedPlane` и replay-overlay: рассмотреть только при необходимости согласовать несколько переходов. Текущий infinite transition не требует замены. |
| FlexBox / Grid | `RouteBuilderScreen.kt`, FlowRow с кнопками: FlexBox полезен при расширении панели и адаптации к ширине. Grid можно рассмотреть для будущего режима карточек `ParcelListScreen.kt`; сейчас обычный список проще. |
| LazyLayoutCacheWindow | `ParcelListScreen.kt`, LazyColumn: измерить прокрутку длинного списка после импорта mock-посылок; настраивать окно в layout, только если default-prefetch недостаточен. Это компромисс памяти и времени подготовки, не безусловное ускорение. |
| Stable / expressive Material 3 | TopAppBar во всех экранах уже получает stable API без редизайна. `SettingsScreen.kt`, ThemeSettings — возможная группа toggle buttons; SampleDataSettings — expressive progress. Оба изменения требуют отдельного решения по UX. |
| Recomposition Tracing / Perfetto | `ParcelRouteMap.kt` при replay и движении камеры, `ParcelMapScreen.kt` с AnimatedPlane, `ParcelListScreen.kt` при импорте: установить причины рекомпозиций. Сбор state read/write stack traces включать только для диагностики, отдельно от измерения итоговой производительности. |

## Официальные источники

- [November 2026 Release](https://developer.android.com/blog/posts/jetpack-compose-november-2026-release).
- [BOM mapping](https://developer.android.com/develop/ui/compose/bom/bom-mapping), [точный POM нового BOM](https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2026.12.00/compose-bom-2026.12.00.pom), [POM прежнего BOM](https://dl.google.com/dl/android/maven2/androidx/compose/compose-bom/2026.03.01/compose-bom-2026.03.01.pom).
- [Compose UI](https://developer.android.com/jetpack/androidx/releases/compose-ui), [Foundation](https://developer.android.com/jetpack/androidx/releases/compose-foundation), [Runtime](https://developer.android.com/jetpack/androidx/releases/compose-runtime), [Animation](https://developer.android.com/jetpack/androidx/releases/compose-animation), [Material 3](https://developer.android.com/jetpack/androidx/releases/compose-material3).
- [Минимальный AGP для SDK](https://developer.android.com/build/releases/about-agp), [AGP 9.3 release notes](https://developer.android.com/build/releases/agp-9-3-0-release-notes), [Kotlin/Gradle/AGP compatibility](https://kotlinlang.org/docs/gradle-configure-project.html), [Compose Compiler setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler).

Применены установленные Google skills `android-cli` (SDK) и `jetpack-compose-performance` (оценка будущих API). Commit и push не выполнялись.

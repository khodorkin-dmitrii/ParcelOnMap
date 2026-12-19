# Compose Blur Research Lab — Phase 1: Implementation

## 1. Цель исследования

Стенд реализован для последующего раздельного изучения стоимости источника контента, захвата/записи, повторной отрисовки, уменьшения разрешения и Blur. Подготовлены четыре независимые сцены и 35 воспроизводимых пресетов. В Phase 1 выполнена проверка реализации и сборки; performance testing, установка APK, визуальные проверки на телефоне и запись трасс не выполнялись. Выводов о скорости отдельных подходов этот документ не делает.

Вопросы для Phase 2: стоимость Uniform/Progressive Blur, влияние радиуса, площади и числа панелей, стоимость GraphicsLayer replay без CPU Bitmap, этапы Google Maps snapshot pipeline, downsampling, пространственное совмещение и задержка фона.

Перед изменениями изучены AGENTS.md, существующие экраны карты, обе документации о production Blur, настройки, Navigation 3, тема, Version Catalog и Gradle-конфигурация. Работа начата в `master`. Уже существовавшие изменения `docs/map-panel-blur.md` и `docs/map-panel-blur-explained.md` сохранены. Production-файлы `MapPanelSurface.kt`, `MapPanelBackdropEffect.kt`, `ParcelRouteMap.kt`, `ParcelMapScreen.kt`, `RouteBuilderScreen.kt` не изменены.

Проверенные версии: Compose BOM `2026.12.00`, Compose core `1.13.1`, Material 3 `1.5.0`, Kotlin `2.4.21`, AGP `9.3.3`, Gradle `9.5.0`, compileSdk `37.1`, minSdk `24`, targetSdk `36`. Зависимости и SDK-уровни не обновлялись.

Использованы установленные официальные Google skills `jetpack-compose-performance`, `android-cli`, `testing-setup`, `navigation-3`: рекомендации по draw-phase state reads, lifecycle, GraphicsLayer, type-safe destinations и проверкам чистой логики. Их широкие предложения по установке тестовых библиотек/профилированию ограничены условиями текущей задачи: новых библиотек, device tests и профилирования нет.

API проверены по исходникам именно установленных `ui-android:1.13.1`, `ui-graphics-android:1.13.1`, `material3-android:1.5.0`, загруженным с Google Maven в игнорируемый `build/blur-lab-api`. Проверены `Modifier.blur`, draw-phase `BlurScope`, `BlurStop`, `BlurRadiusSpec.linearGradient`, `GraphicsLayer.record`, `drawLayer`, `rememberGraphicsLayer` и новый Slider API с `SliderState`.

Официальные источники:

- [November 2026 release](https://developer.android.com/blog/posts/jetpack-compose-november-2026-release) — Progressive Blur и требования релиза.
- [Blurring in Compose](https://developer.android.com/develop/ui/compose/graphics/blur/overview) — surface blur, границы слоя и ограничения платформы.
- [Graphics modifiers](https://developer.android.com/develop/ui/compose/graphics/draw/modifiers) — запись/повторная отрисовка GraphicsLayer.
- [Macrobenchmark overview](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview) — следующий этап, без создания benchmark-модуля сейчас.
- [GoogleMap.snapshot](https://developers.google.com/maps/documentation/android-sdk/reference/com/google/android/gms/maps/GoogleMap#snapshot(com.google.android.gms.maps.GoogleMap.SnapshotReadyCallback)) — используемый проектом API асинхронного снимка карты; доступность проверена также компиляцией против установленного Maps SDK.

## 2. Реализованная архитектура

### Компоненты и состояние

Лаборатория находится в `:ui`, пакет `com.yavin.parcelonmap.ui.blurlab`. Новый Gradle-модуль, DI bindings, ViewModel, Repository и хранилище настроек не добавлены.

- `BlurLabConfig` — immutable конфигурация с независимыми source/acquisition/algorithm/appearance и проверкой комбинаций.
- `BlurLabPresets` — единый типизированный реестр, а не копии экранов.
- `BlurLabScreen` — общий владелец состояния; конкретная сцена выбирается type-safe параметром `LabScreen`.
- `BlurLabScaffold` — slot API для controls, скрытого управления и экспериментального контента.
- `BlurLabSettingsSheet` — общий ModalBottomSheet с дополнительной секцией конкретной сцены.
- `LabPanels` — одни и те же верхняя/нижняя панели и опциональный режим Four.
- `LabClock` — elapsed time, Play/Pause/Resume, Restart; источник движения на frame clock.
- `LabBackdrop` — графические ресурсы одной сцены и регистрация draw-consumers.
- `LabDiagnostics` / tracing — отключаемая инфраструктура будущих измерений.

Навигация использует существующий Navigation 3 и сериализуемые `AppRoute`: Home и четыре отдельных destination. У destination есть `preset` и `benchmark` параметры для будущего программного открытия. Повторный переход в уже верхний destination не добавляет дубликат. Back использует существующий back stack. Новых Activity, exported-компонентов и внешних deep links нет.

### Изоляция сборок

Общий код лаборатории расположен в `ui/src/blurLab`, подключён только к `debug` и `benchmark` через новый AGP DSL `sourceSets.kotlin.directories` / `res.directories`. Точка интеграции приложения находится в `app/src/blurLab`, также только для этих вариантов. Обычный `release` получает небольшой пустой bridge из `app/src/release`; экспериментальные renderer/UI/resources в него не входят. Классы сериализуемых маршрутов остаются в main, но lab destinations в release не регистрируются.

`benchmark` наследует release-конфигурацию, имеет `isDebuggable = false` и локальную debug-подпись. Для `:data` используется существующий release через `matchingFallbacks`. Это подготовленный release-like вариант, а не завершённый Macrobenchmark setup: R8 остаётся выключенным, как в существующем release. Перед измерениями нужно отдельно согласовать профиль оптимизации и добавить profileable-конфигурацию и benchmark-модуль. Доступность лаборатории не зависит от `BuildConfig.DEBUG`.

### Ресурсы и lifecycle

Clock, camera updates, snapshot capture и диагностический таймер работают только в `RESUMED`. Уход с destination отменяет работы. `rememberGraphicsLayer` освобождает слои при удалении композиции; Restart/смена пресета создают новый backdrop и новый layer. Тяжёлые ресурсы не сохраняются в SavedStateHandle/rememberSaveable и не имеют глобальных ссылок на Activity/View.

Изображение готовится один раз на `Dispatchers.Default` на время посещения экрана. Слайдеры его не пересоздают. Снимки карты удерживаются как текущий кадр, рабочий mutable buffer и временный результат обработки; коллекции истории кадров нет. Bitmap не вызывается `recycle()` во время использования рендерером: после удаления ссылок освобождением управляет runtime. На диск снимки не пишутся, наружу не отправляются.

## 3. Как открыть лабораторию

1. Выбрать `app:debug` или `app:benchmark` в Android Studio и собрать приложение.
2. Открыть Settings из существующего экрана приложения.
3. Нажать action с иконкой колбы в TopAppBar — Compose Blur Lab.
4. Выбрать Image, Compose List, Google Maps или Calibration Lab.
5. В горизонтальной строке управления выбрать пресет, нажать Play; Pause/Play продолжает тот же elapsed time. Restart останавливает и возвращает сценарий в начало. Reset восстанавливает текущий пресет.

Settings открывает BottomSheet. После ручного изменения параметров отображается Custom. Несовместимые комбинации остаются явно помечены `Unavailable` с объяснением, а renderer не запускается. Выбранный алгоритм не заменяется другим молча.

Hide скрывает обычную строку controls. Show controls возвращает её. Benchmark перезапускает сцену, фиксирует текущую конфигурацию и отключает диагностический overlay; настройки и пресеты недоступны до выхода обратно. Конфигурация может быть именованным пресетом или Custom. Опция tracing сохраняется, если включена перед входом в Benchmark.

В скрытом режиме слева в строке зарезервирована прозрачная область 48 dp с semantics `Start scenario` / `Pause scenario` и tags `blur_lab_start` / `blur_lab_stop`. Она нужна для будущей автоматизации. Show controls также останавливает сценарий и возвращает Interactive. Back доступен обычным способом.

TopAppBar и строка управления находятся вне исследуемой области и никогда не записываются в фон. Их место сохраняется при скрытии controls: размер viewport между режимами не меняется. Заголовок, Back и возврат управления остаются вне viewport; это не режим fullscreen benchmark.

UI лаборатории использует английский язык, как существующее приложение. Названия API, пресетов, параметров и единицы остаются английскими. Используется существующая Material 3 тема, Typography, светлая/тёмная палитра. Новых локалей нет; описание action вынесено в lab-only resources. Иконка — маленький локальный vector без зависимости на расширенный icon pack.

## 4. Реализованные экраны

### Image Lab

Источник — локально созданный детализированный растровый Bitmap 1200×1600: цветные клетки, тонкие линии, текст, контрастные границы. Сети и production repository нет. Готовность выставляется после подготовки изображения и layout.

Поддержаны Static/Animated image, horizontal/vertical pan, zoom, combined pan+zoom, rotation и отдельный Radius motion при неподвижной картинке. Оригинал и повторная копия используют один `LabClock`, transform и viewport. Изображение рисуется с запасом вокруг crop.

Direct применяет Blur ко всей исходной поверхности; панели остаются отдельным чётким foreground. RepeatedImage сохраняет резкий оригинал, рисуя согласованную копию только под панелями. Доступны None, Uniform, Progressive и сравнение Progressive 16–16 с Uniform 16. В Radius motion image draw не читает clock: время читает только effect configuration, поэтому изменение радиуса само по себе не перезаписывает image display list. Downsampling реализован для repeated backdrop. В Direct режиме factor > 1 явно недоступен: отдельный low-resolution pipeline исходной поверхности не реализован.

### Compose List Lab

Одна LazyColumn на 200 детерминированных элементов со стабильными Int keys и contentType. Уровни Simple/Normal/Complex меняют высоту и состав строк: текст/блоки, локальные картинки/карточки, дополнительные элементы. При автоматической прокрутке позиция вычисляется из elapsed time и фиксированной высоты строки. На границе диапазона список возвращается в начало. В Pause возможна ручная прокрутка.

Для backdrop записывается единственный GraphicsLayer. Оригинал рисуется из него; панели повторно используют ту же запись с переводом координат. Второй LazyColumn, дублирования полной композиции и `toImageBitmap()` нет. Без acquisition список рисуется напрямую.

### Google Maps Lab

Собственный GoogleMap, CameraPositionState и локальная геометрия маршрута; production ViewModel, GPS, БД и DataStore не используются. Начало: London, `51.5074, -0.1278`, zoom 14. Поддержаны horizontal/vertical pan, ускорение Fast, zoom и движение камеры вдоль фиксированного route replay. Ручные gestures доступны.

Открытие остальных лабораторий карту не создаёт. После onMapLoaded выполняется один подготовительный snapshot в snapshot-пресетах; он не является измеряемым запуском. Обычный fixed/adaptive цикл работает после Play, останавливается на Pause. C8 обновляет кадр по событию settled camera: scripted motion явно учитывается, чтобы мгновенные `camera.move` не выдавались за реальную остановку; финальный кадр захватывается после Pause или завершения ручного gesture.

Stage Capture не масштабирует и не публикует bitmap. Stage Scale подготавливает уменьшенный кадр, но не отображает его. Publish отдельно рисует фон с None/Uniform/Progressive. Частоты: 1/4/8/15/30 FPS и 0 = sequential as fast as possible. Fixed — бюджет между началами запросов; фактическая частота callback отличается. Adaptive использует camera flow с conflate и интервалом `elapsed × 6`, обычно 250–1000 мс; выбранный более медленный fixed budget учитывается как нижняя граница. C9 дополнительно ограничивает bitmap до 512 px по длинной стороне, как production-политика.

Один gate на экземпляр карты не допускает параллельных snapshot in flight, включая смену конфигурации. При отмене caller gate освобождается только callback; старый callback не публикует кадр. SDK не предоставляет cancel token для отдельного snapshot. Рабочий buffer используется только при совпадении размеров; используется фактический результат callback. Перед публикацией создаётся отдельное изображение, которое SDK не перезаписывает.

При смене viewport/pipeline выполняется новая подготовка; кадр неправильного размера не рисуется. Ошибка/отсутствие snapshot отображается явно, готовность не объявляется. Карта требует обычного Maps API key и доступности SDK/тайлов; стенд не превращает её в offline fixture.

### Calibration Lab

Фон создаётся Compose-примитивами: vertical/horizontal stripes, checkerboard, grid, color bars, мелкие геометрические элементы/координатный текст. Параметры: stripe/grid size в физических px, направление, speed, 100/300/600/1200 px/s при Normal, две палитры и alignment markers. MotionSpeed дополнительно умножает выбранную скорость на 0.5/1/2; единицы px не выдаются за dp.

Паттерн продолжается под панелями и использует общий GraphicsLayer/Blur pipeline. D4 задаёт simulated delay: время подложки квантуется к выбранным 30/15/8/4/1 Hz. Это **симуляция времени содержимого**, а не эмуляция затрат Google Maps и не обещание соответствующей частоты GPU/record. Оригинал продолжает двигаться каждый frame. Для delayed replay примитивы записываются отдельно с квантованным временем, чтобы ссылки на обновляемые child display lists не уничтожали визуальную задержку. CPU Bitmap нет.

## 5. Rendering pipelines

### Direct surface blur

```text
Prepared local Bitmap → full-viewport image draw → optional Blur layer → screen
                                                                ↑
                                         separate clear sample panels
```

Захвата нет. Transform зависит от общего времени. В Direct downsampling не реализован и не имитируется визуальным scale.

### Repeated image backdrop

```text
Prepared Bitmap ── shared transform/time ──→ original sharp image
            └──── same transform/time ────→ panel-region redraw + overscan
                                            → reduced effect surface
                                            → optional Blur → upscale
                                            → rounded clip → tint → clear foreground
```

Новых CPU Bitmap для копии нет: используется повторная drawImage-команда.

### GraphicsLayer backdrop

```text
One Compose background → GraphicsLayer.record → original drawLayer
                                    └───────→ translated panel replay + overscan
                                              → reduced effect surface
                                              → optional Blur → upscale
                                              → final clip → tint → foreground
```

Запись охватывает только фон. Панели, toolbar и diagnostics не включаются в неё. Background draw уведомляет зарегистрированные ReplayNode и инвалидирует только их draw, без state-записей для рекомпозиции foreground и без рекурсивной записи собственных панелей. List scroll position также читается в draw-модификаторе записи, чтобы учитывать прокрутку child layers. Координаты запрашиваются из LayoutCoordinates при draw; geometry не прокидывается через покадровое Compose state.

### Google Maps snapshot backdrop

```text
Google Maps → snapshot request → callback → [Capture ends here]
                               → bitmapScale on Default → [Scale ends here]
                               → immutable image publication
                               → translated panel draw → optional Blur
                               → final clip → tint → clear foreground
```

Snapshot — асинхронный снимок отдельного renderer, а не синхронный backdrop. Полностью избавиться от временного отставания карты этот pipeline не может.

### Downsampling

Для backdrop-панели логическая ширина/высота effect surface задаётся как `ceil((panelPixels + 2 × overscanPixels) / factor)`. Радиус Blur делится на factor. Малый слой затем увеличивается в factor раз, сохраняя экранный радиус в dp. При factor > 1 используется отдельный offscreen layer; это дополнительная операция, которую нужно учитывать в сравнении. Оригинальный Compose-фон остаётся полноразмерным.

В Map pipeline сначала дополнительно уменьшается сам CPU Bitmap; исходный snapshot всё равно полноразмерный. C9 вместо factor использует production cap ≤512 px и полноразмерную effect surface — это явное отличие C9 от C6/C7. Диагностика показывает размеры snapshot/frame и последней отрисованной panel effect surface в px. Это размеры, переданные Compose; физические GPU allocations/внутренние буферы драйвера ещё не профилировались.

Uniform/Progressive по умолчанию используют overscan в три максимальных радиуса, чтобы семплировать фон вокруг панели, а финальная форма обрезается после эффекта. Для контрольных сравнений можно независимо зафиксировать sampling margin: 0/48/72/144 dp вместо Auto (-1). Нулевой/малый запас выбран намеренно для исследования границ, он не исправляется молча. Начало/конец Progressive gradient смещены с учётом overscan и относятся к видимой области панели. На внешней границе viewport данных за пределами исходного источника нет, применяется edge clamp. Этот край нужно отдельно проверить в Phase 2; запас не является гарантией полного отсутствия артефактов любого GPU kernel.

Отдельная опция Offscreen control создаёт принудительный слой без RenderEffect; она совместима только с backdrop acquisition и алгоритмом None. С фиксированным sampling margin это позволяет подготовить контрольную тройку Custom: replay без дополнительного слоя → replay с offscreen layer без Blur → replay с Blur. В последнем случае Offscreen control выключается явно, а слой создаёт сам Blur modifier. Геометрия и прочие параметры остаются одинаковыми. Опция не включена ни в одном baseline по умолчанию.

## 6. Матрица пресетов

Общие параметры: overlay 0.68, corner 24 dp, высота обеих стандартных панелей 180 dp, motion Normal; Uniform 16 dp, Progressive 12–24 dp. Все сценарии начинают движение только по Play. Image/List/Calibration используют локальный контент. Под `Implemented` понимаются реализованный pipeline и проверенная компиляция, а не визуальная/device/performance-валидация.

| ID | Screen | Background | Acquisition | Algorithm | Radius, dp | Downsampling | Snapshot rate | Status | Что позволяет измерить |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| A0 | Image | Animated image | None | None | — | 1x | — | Implemented | Исходный image draw, без панелей |
| A1 | Image | Animated image | None | None | — | 1x | — | Implemented | Обычные translucent panels |
| A2 | Image | Animated image | RepeatedImage | None | — | 1x | — | Implemented | Повторная отрисовка без Blur |
| A3 | Image | Animated image | RepeatedImage | Uniform | 8 | 1x | — | API 31+ | Малый радиус |
| A4 | Image | Animated image | RepeatedImage | Uniform | 16 | 1x | — | API 31+ | Базовый Uniform |
| A5 | Image | Animated image | RepeatedImage | Uniform | 24 | 1x | — | API 31+ | Больший радиус |
| A6 | Image | Animated image | RepeatedImage | Progressive | 0–16 | 1x | — | API 33+ | Градиент от резкого фона |
| A7 | Image | Animated image | RepeatedImage | Progressive | 8–24 | 1x | — | API 33+ | Градиент 8–24 |
| A8 | Image | Animated image | RepeatedImage | Progressive | 12–24 | 1x | — | API 33+ | Аналог диапазона production |
| A9 | Image | Animated image | Direct | Uniform | 16 | 1x | — | API 31+ | Blur всей поверхности |
| A10 | Image | Animated image | Direct | Progressive | 12–24 | 1x | — | API 33+ | Progressive всей поверхности |
| A11 | Image | Animated image | RepeatedImage | Progressive | 16–16 | 1x | — | API 33+ | Constant-radius Progressive API |
| B0 | List | Compose list | None | None | — | 1x | — | Implemented | Одна исходная LazyColumn |
| B1 | List | Compose list | None | None | — | 1x | — | Implemented | Opaque panels |
| B2 | List | Compose list | None | None | — | 1x | — | Implemented | Translucent panels |
| B3 | List | Compose list | GraphicsLayer | None | — | 1x | — | Implemented | Record + replay без Blur |
| B4 | List | Compose list | GraphicsLayer | Uniform | 16 | 1x | — | API 31+ | Layer + Uniform |
| B5 | List | Compose list | GraphicsLayer | Progressive | 12–24 | 1x | — | API 33+ | Layer + Progressive |
| B6 | List | Compose list | GraphicsLayer | Uniform | 16 | 4x | — | API 31+ | Reduced effect surface |
| B7 | List | Compose list | GraphicsLayer | Progressive | 12–24 | 4x | — | API 33+ | Reduced progressive surface |
| C0 | Map | Google Maps | None | None | — | 1x | Off | Implemented | Карта без snapshot и панелей |
| C1 | Map | Google Maps | None | None | — | 1x | Off | Implemented | Opaque panels |
| C2 | Map | Google Maps | None | None | — | 1x | Off | Implemented | Translucent panels |
| C3 | Map | Google Maps | MapSnapshot / Capture | None | — | 1x | Fixed 4 | Implemented | Request + callback без scale/draw |
| C4 | Map | Google Maps | MapSnapshot / Scale | None | — | 4x Bitmap | Fixed 4 | Implemented | Добавление bitmap processing |
| C5 | Map | Google Maps | MapSnapshot / Publish | None | — | 4x | Fixed 4 | Implemented | Добавление отображения/offscreen |
| C6 | Map | Google Maps | MapSnapshot / Publish | Uniform | 16 | 4x | Fixed 4 | API 31+ | Добавление Uniform |
| C7 | Map | Google Maps | MapSnapshot / Publish | Progressive | 12–24 | 4x | Fixed 4 | API 33+ | Добавление Progressive |
| C8 | Map | Google Maps | MapSnapshot / Idle | Progressive | 12–24 | 4x | Settled event | API 33+ | Отсутствие обновления во время pan |
| C9 | Map | Google Maps | MapSnapshot / Adaptive | Progressive | 12–24 | Bitmap ≤512px, effect 1x | Adaptive | API 33+ | Production rate/cap policy |
| D0 | Calibration | Moving grid | None | None | — | 1x | — | Implemented | Исходный процедурный фон |
| D1 | Calibration | Moving grid | GraphicsLayer | None | — | 1x | — | Implemented | Проверка совмещения replay |
| D2 | Calibration | Moving grid | GraphicsLayer | Uniform | 16 | 1x | — | API 31+ | Совмещение с Uniform |
| D3 | Calibration | Moving grid | GraphicsLayer | Progressive | 12–24 | 1x | — | API 33+ | Совмещение с Progressive |
| D4 | Calibration | Moving grid | Delayed GraphicsLayer primitives | Progressive | 12–24 | 1x | Simulated 4 Hz content | API 33+ | Визуальная временная задержка |

Blur-пресеты недоступны без hardware acceleration и в Preview; требуемый API level проверяется явно. На неподдерживаемом устройстве не показывается неразмытый fallback под видом выбранного Blur. Остальные baseline-сценарии доступны без Blur. Direct downsampling >1 недоступен с объяснением. Полный GPU/device результат пока не подтверждён, в том числе для B6/B7 и D4.

## 7. Baseline и корректность сравнений

A0/A1, B0/B1/B2, C0/C1/C2 и D0 не создают экспериментальный GraphicsLayer, Blur modifier, RenderEffect, snapshot request или уменьшенный bitmap. Обычные clipping/layout слои стандартных Material/Compose компонентов могут присутствовать. Это не обещание отсутствия вообще любых системных GPU layers. Для движения работают только необходимые конкретной сцене clock/scroll/camera jobs; неподвижный baseline не опрашивается по таймеру.

A2 и B3 намеренно оставляют acquisition/replay, но полностью обходят Blur modifier — это отдельные промежуточные baseline. Radius = 0 не заменяет None. C3 не масштабирует и не отображает снимки; C4 не публикует кадр; C5 не применяет Blur. Смена snapshot режима удаляет capture effect, а не только скрывает результат.

Источники искажения будущих сравнений:

- GPU/Compose могут оптимизировать constant-radius Progressive; сравнивается выбранный API path, нельзя заранее обещать отдельный shader backend.
- В Auto overscan зависит от максимального радиуса: увеличение радиуса также меняет площадь effect surface. Для строгого отделения площади нужно выбрать уже реализованный фиксированный sampling margin. Стоимость дополнительного offscreen слоя можно исследовать отдельной опцией Offscreen control без Blur.
- При factor >1 добавлен offscreen/composite слой; C4→C5 включает не только drawImage, но и panel rendering. Сопоставлять нужно полные конфигурации.
- C9 отличается и cap-размером, и rate policy, поэтому C7→C9 не изолирует только adaptive throttling. Для этого нужно создать Custom с одинаковыми размерами.
- D4 моделирует квантуемое время, а не производительность snapshot pipeline.
- Прокрутка списка циклическая; перескок начала нельзя смешивать с обычными steady-state участками.
- Four может давать перекрывающиеся панели на невысоком viewport. Для сравнения количества слоёв фиксируются высоты, площадь и device geometry.
- Размер viewport, density, refresh rate, тема, diagnostics/tracing, прогрев image upload/Maps/шейдеров, сеть и кэш тайлов должны совпадать.
- Лабораторные toolbar/возврат управления не записываются, но остаются частью окна приложения и могут участвовать в общих метриках кадра.

## 8. Диагностическая инфраструктура

Tracing выключен по умолчанию. Синхронные CPU sections используют официальный `androidx.core.os.trace` с гарантированным закрытием; asynchronous sections — Android Trace API на API 29+ с уникальным cookie и закрытием при callback, отмене и завершении lifecycle. В minSdk 24–28 async markers пропускаются, но сама сцена доступна.

Подготовлены `BlurLab.scenario`, `layerRecord`, `layerDraw`, `backgroundDraw`, `snapshotRequest`, `snapshotAwait`, `bitmapScale`, `framePublish`. Сценарный async span активен только во время Play и RESUMED. CPU section вокруг draw-команд не является GPU render time; `snapshotRequest` измеряет только вызов SDK. `snapshotAwait` отражает ожидание callback, а не GPU-only стоимость снимка.

Все сопоставимые диагностические timestamps используют `SystemClock.elapsedRealtimeNanos()`:

- requestNs — перед отправкой SDK request;
- callbackNs — в callback;
- publishedNs — после CPU preparation перед публикацией;
- drawnNs — при выдаче drawImage-команды для опубликованного кадра;
- frameRequestNs/frameCallbackNs — timestamps именно опубликованного кадра.

`drawnNs` не означает presentation на дисплее. Maps SDK не сообщает момент происхождения пикселей: разность draw−request — оценка задержки pipeline, не точный возраст исходных пикселей. Callback−request, publish−callback и draw−publish можно анализировать отдельно по сохранённым значениям/sections. Timestamp frame clock используется только для elapsed motion; он не подмешивается к абсолютным timestamps SDK pipeline.

Есть counters requested/received/failures, размеры source/frame/effect layer, CPU request/processing duration и средняя callback rate с первого callback. Эта session rate включает подготовку и паузы — не steady-state FPS и не FPS интерфейса. Подготовительный snapshot учитывается в counters; будущий benchmark должен отделять его по ready и scenario span. Для обновления во время измеряемого участка используются callback timestamps/traces, а не среднее за всё посещение.

Overlay выключен по умолчанию, обновляется не чаще 2 Hz и только в RESUMED; показывает preset/Custom, алгоритм, эффективные экранные радиусы, downsampling, bitmap/layer размеры и counters. В Benchmark он отсутствует. Периодического логирования кадров и самодельного UI FPS counter нет.

Semantics локально включают `testTagsAsResourceId` только для lab UI. Основные tags:

```text
blur_lab_home
blur_lab_open_image / list / map / calibration
blur_lab_image / list / map / calibration
blur_lab_preset_A0 … blur_lab_preset_D4
blur_lab_ready
blur_lab_running
blur_lab_start / blur_lab_stop
blur_lab_scenario_A0 … blur_lab_scenario_D4
blur_lab_scenario_custom_<stable configuration-string hash>
```

ready означает подготовленные ресурсы и размеры, для Map — onMapLoaded и завершённую подготовку выбранного snapshot stage. Это не гарантия сетевого прогрева всех будущих тайлов. running отражает запущенный сценарий, а не подтверждение отдельного GPU кадра. Custom hash удобен для различения конфигураций; для точного воспроизведения сохраняется сама конфигурация, а не только короткий hash.

## 9. Технические решения и компромиссы

GraphicsLayer backdrop реализован без CPU Bitmap для List/Calibration. Запись и replay находятся в одном Compose draw pipeline; source layer общий, поэтому нет отдельного snapshot clock для обычного replay. Draw-consumers инвалидируются после обновления source; foreground не захватывается и не размывается. В D4 независимое содержимое delayed layer записывается примитивами с sampled time — это намеренное исключение синхронизации.

Для Image repeated draw совпадение обеспечивается общими исходным Bitmap, временем, функцией transform и viewport. Для панелей используется перевод между координатами источника и панели. Для карты используется отдельный асинхронный frame; при изменении размеров он инвалидируется. Смена пресета/Restart сбрасывает backdrop, clock, scroll/camera origin и diagnostics. Визуальная корректность совмещения ещё требует разрешённых пользователем проверок Phase 2.

Downsampling действительно меняет размеры запрашиваемой effect surface; Map дополнительно меняет размеры подготовленного Bitmap. Это не только scale результата уже полноразмерного Blur. Радиусы и gradient offsets пересчитываются с density/factor/overscan. Физические GPU allocations могут зависеть от HWUI/драйвера и будут проверяться отдельно, а не выводиться из CPU timings.

Дополнительные слои возможны из-за самого Blur, final clipping, forced Offscreen при downsampling и стандартных компонентов. `Modifier.blur` является surface blur и не захватывает предыдущие composables автоматически. GraphicsLayer не решает получение пикселей отдельного Maps renderer: для карты сохранён официальный snapshot pipeline. Custom AGSL и сторонние blur-библиотеки не применяются.

C9 воспроизводит production-политику acquisition/rate/cap в лабораторной реализации, но не вызывает production-компоненты и не копирует их бизнес-состояние. Геометрия панелей в лаборатории стандартная; показатели C9 нельзя объявлять замером production screen.

Основные ограничения: API 31/33 и hardware; отсутствие Direct downsampling; асинхронный Maps frame без source timestamp/cancel token; потребность карты в SDK/network; небольшой экспериментальный UI без сохранения настроек после удаления destination; отсутствие проведённой device-валидации. Это ограничения текущего этапа, а не вывод о преимуществе одного метода.

## 10. Результаты проверки сборки

Проверки выполняются с JDK, заданным пользовательским JAVA_HOME, и локальным Gradle user home `.gradle`:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
.\gradlew.bat --gradle-user-home .gradle assembleDebug assembleRelease `
  :app:assembleBenchmark :ui:assembleBenchmark lint lintRelease lintBenchmark `
  :app:testDebugUnitTest --rerun :ui:testDebugUnitTest --rerun `
  :data:testDebugUnitTest --rerun `
  --continue --stacktrace --console plain
git diff --check
```

Финальный полный прогон текущего кода завершился `BUILD SUCCESSFUL in 51s`: 403 задачи, 73 выполнено, 330 up-to-date. Лог — `build/blur-lab-validated.log`. Все три host test tasks в этом прогоне действительно выполнены с `--rerun`, а не взяты из кэша результатов.

| Проверка | Результат |
| --- | --- |
| assembleDebug / assembleRelease, применимые модули | Успешно |
| app:assembleBenchmark / ui:assembleBenchmark | Успешно |
| Host-side unit tests | 31 test: app 20, ui 9, data 2; 0 failures/errors/skipped |
| lint / lintRelease / lintBenchmark | Успешно, 0 errors |
| Новые lint issues в `src/blurLab` | 0 |
| Состав UI JAR | debug 76 lab classes, benchmark 76, release 0 |
| Benchmark merged manifest | debuggable отсутствует, то есть false по умолчанию; minSdk 24 / targetSdk 36 |
| git diff --check | Успешно; Git сообщает только о преобразовании LF→CRLF |

Добавлено 6 JVM tests чистой логики лаборатории; старые тесты сохранены. В более ранних прогонах часть неизменившихся suites была up-to-date; отдельно все три suites также выполнены с task-local `--rerun`:

```powershell
.\gradlew.bat --gradle-user-home .gradle :app:testDebugUnitTest --rerun `
  :ui:testDebugUnitTest --rerun :data:testDebugUnitTest --rerun `
  --stacktrace --console plain
```

Лог отдельного повторного запуска — `build/blur-lab-unit-tests-rerun.log` (`BUILD SUCCESSFUL`, 3 test tasks выполнены). После последующих правок код повторно проверен полным финальным прогоном выше. Зарегистрированные host suites относятся к debug; release/benchmark проверены компиляцией, сборкой и Lint.

Оставшиеся warnings относятся к существующему коду/конфигурации: UI — 3 (`VectorRaster`, `VectorPath`, `UseOfNonLambdaOffsetOverload` в `ParcelMapScreen.kt`); app — 42 в каждом варианте (`AndroidGradlePluginVersion`, `GradleDependency`, `NewerVersionAvailable`, `OldTargetApi`, `UnusedResources`, `VectorPath`). Data — без Lint issues. Ранее существовавшие Kotlin deprecations системных status/navigation bar colors в Theme.kt не мигрировались. Предупреждения не подавлялись, targetSdk не повышался.

Первый sandbox-прогон не смог открыть внешний `debug.keystore.lock`; повтор с доступом к штатному Android SDK/keystore прошёл. Один последующий прогон получил ошибку incremental `packageBenchmark` без причины в кратком выводе; отдельный повтор с `--stacktrace` успешно собрал benchmark. Причина не установлена, проверки не отключались. Не следует приписывать эту ошибку renderer без дополнительных данных.

В процессе проверки устранены новые deprecated Slider API, рекомендация createBitmap KTX и условная обёртка Trace, которую Lint помечал UnclosedTrace. Используется штатная trace-функция с try/finally, suppressions не добавлены.

Не выполнялись: connected tests, установка/запуск APK, управление смартфоном, визуальные/device tests, automated swipes, измерение FPS/jank/GPU/memory, Perfetto и Macrobenchmark. Commit/push не выполнялись.

## 11. Подготовка к Phase 2

Предлагаемый порядок после отдельного согласования:

1. Проверить визуально D0→D1, затем D2/D3 на поддерживаемом устройстве: совмещение, overscan, края viewport, обе темы, разные density и размеры. D4 использовать как явно искусственную задержку.
2. Проверить Image A0/A1/A2, затем A3–A8 и A11 с одинаковыми geometry/motion. Отдельно A9/A10: площадь Direct отличается от двух панелей.
3. Зафиксировать sampling margin/площадь, сравнить replay с Offscreen control и без него, затем Blur, radius, Both/Four и downsampling 1/2/4/8; подтвердить реальные GPU surface dimensions, а не только параметры layout.
4. Исследовать List B0–B5 по уровням сложности, затем B6/B7. Проверить отсутствие stale replay и лишних invalidations на ручном и scripted scroll.
5. Прогреть Maps, сравнить C0–C7 по этапам с одинаковой траекторией. Отдельно rate sweep и fixed/adaptive при одинаковых bitmap/effect dimensions. C8/C9 анализировать как отдельные стратегии, а не замену контрольной пары.
6. Создать `com.android.test` Macrobenchmark-модуль, выбрать одинаковые R8/profile/compilation настройки, добавить profileable manifest для benchmark, при необходимости стабилизировать rotation/window geometry и обеспечить программный вход в route/preset.
7. Автоматизация ждёт ready, отделяет подготовку, запускает через start tag, использует running/scenario ID, останавливает через stop и повторяет после Restart. Проверить, что выбранный UI Automator корректно видит tags semantics.
8. Снимать FrameTiming/Perfetto, асинхронные SDK интервалы, bitmap processing и GPU allocations, отделяя CPU submit от GPU/presentation. Сохранять полную конфигурацию, viewport, device, режим сети/тайлов и исходные данные.

Эти эксперименты в Phase 1 не запускались. До них результат нельзя считать доказательством большей скорости GraphicsLayer или Progressive Blur.

## 12. Изменённые файлы

Новые файлы:

- `ui/src/blurLab/java/com/yavin/parcelonmap/ui/blurlab/BlurLabConfig.kt` — конфигурация, ограничения, 35 пресетов, чистые расчёты.
- `BlurLabRuntime.kt` в том же пакете — frame clock, tracing, diagnostics.
- `BlurLabRendering.kt` — effect modifier, source recording, ReplayNode, одинаковые sample panels, overscan/downsampling.
- `BlurLabScenes.kt` — подготовка локального Bitmap, Image/List/Calibration sources.
- `BlurLabMap.kt` — независимая карта, camera motion и staged snapshot pipeline.
- `BlurLabSettings.kt` — общий BottomSheet и настройки сцен.
- `BlurLabScreen.kt` — Home, общий experiment host, scaffold, управление и semantics.
- `ui/src/blurLab/res/drawable/ic_blur_lab.xml`, `values/strings.xml` — локальная иконка и описание action.
- `ui/src/testDebug/java/com/yavin/parcelonmap/ui/blurlab/BlurLabConfigTest.kt` — проверки реестра, baseline, compatibility, motion и размеров.
- `app/src/blurLab/java/com/yavin/parcelonmap/blurlab/BlurLabIntegration.kt` — debug/benchmark bridge.
- `app/src/release/java/com/yavin/parcelonmap/blurlab/BlurLabIntegration.kt` — release bridge без lab UI.
- `docs/blur-lab-implementation.md` — этот отчёт.

Изменены:

- `ui/build.gradle.kts`, `app/build.gradle.kts` — lab source sets и benchmark variant.
- `app/src/main/java/com/yavin/parcelonmap/navigation/AppRoute.kt`, `AppNavHost.kt` — type-safe destinations и навигация.
- `app/src/main/java/com/yavin/parcelonmap/presentation/settings/SettingsRoute.kt`, `ui/src/main/java/com/yavin/parcelonmap/ui/settings/SettingsScreen.kt` — необязательный action slot настроек, пустой в release.

Изменения двух прежних документов о Blur существовали до начала Phase 1 и не перезаписывались. Generated source archives, APK, отчёты и build logs остаются в игнорируемом `build/`.

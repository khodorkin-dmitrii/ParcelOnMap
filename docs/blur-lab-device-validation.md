# Compose Blur Lab — Phase 1.5: on-device validation

## 1. Executive summary

Проверка выполнена на физическом Samsung SM-S918B / API 37. Все 35 именованных пресетов прошли функциональный smoke: выбор, ready, статическое состояние, Play, Pause, Resume и Restart. Визуальная проверка выполнялась отдельно по PNG и извлечённым кадрам коротких recordings; наличие файла само по себе не считалось PASS.

Обнаружены и исправлены дефекты границ viewport, начальной отрисовки статического image backdrop, обновления Maps snapshot после остановки и accessibility selectors в отдельных popup-окнах. Уточнены diagnostics и calibration fixture; настройки Slider сделаны воспроизводимыми.

Динамический GraphicsLayer backdrop работает без покадрового CPU Bitmap capture; Progressive Blur визуально подтверждён. Отставание Maps snapshot во время движения остаётся особенностью асинхронного SDK, а сохранение устаревшего кадра после остановки исправлено.

По 9 именованным пресетам непосредственно зафиксированы визуальные/функциональные дефекты с последующим retest: A0, A2–A8, C5. Остальные 26 прошли первый полный smoke на версии с уже внесёнными общими UI-исправлениями. Поэтому это не утверждение, что все 26 были исправны в исходном commit: полного сравнительного прогона всех 35 на неизменённой Phase 1 не проводилось. В таблице PASS AFTER FIX означает воспроизведённый дефект соответствующего сценария, а общие изменения UI перечислены отдельно.

Performance benchmarking, Perfetto, CPU/GPU/memory profiling, измерение FPS и frame-time percentiles не выполнялись. Commit/push не выполнялись.

По последнему решению пользователя дополнительные on-device проверки жизненного цикла и светлой темы исключены из объёма этой фазы. Проверка выполнена в исходной System default / dark теме; настройка темы не менялась. Это не PASS для background/resume или light theme.

## 2. Test environment

| Параметр | Фактическое значение |
| --- | --- |
| Исходный commit | `f9f02932e7170d37877266d737710f6347bb8c76` |
| Ветка / рабочая директория в начале | `master`, чистая |
| Device | Samsung Galaxy S23 Ultra, SM-S918B |
| Android / API | Android 17 / API 37 |
| Security patch | 2026-11-05 |
| Resolution | 1080×2316 px |
| Density | Physical 450 dpi; существующий override 420 dpi, без изменений |
| Orientation | Portrait, Rotation0 |
| Исходная тема приложения | System default; системный night mode — yes, фактически dark |
| Hardware acceleration | `LocalView.isHardwareAccelerated == true`, подтверждено runtime semantics всех четырёх экранов |
| Device build variant | debug, обновление через `adb install -r` |
| Compose | BOM 2026.12.00, core 1.13.1, Material 3 1.5.0 |
| Build tools | Kotlin 2.4.21, AGP 9.3.3, Gradle 9.5.0, compileSdk 37.1 |
| SDK levels приложения | minSdk 24 / targetSdk 36, не изменены |
| Инструменты | Android CLI 1.1.16919734; ADB 37.0.3-16887417; FFmpeg 8.1; Python 3.12.10 / Pillow для локального анализа PNG |

Изучены AGENTS.md, [Phase 1 implementation](blur-lab-implementation.md), [production Blur](map-panel-blur.md), [объяснение панелей](map-panel-blur-explained.md) и фактические исходники. Применены установленные Google skills `android-cli`, `jetpack-compose-performance`; ссылки на API и способы сборки сверены с установленными библиотеками. Новых project dependencies нет.

Устройство не сбрасывалось, данные приложения не очищались, APK не удалялся. Не менялись аккаунты, Cloud/API restrictions, billing, refresh rate, animation scales, density, rotation settings или настройки безопасности. Для карты использовались только demo coordinates London, без GPS пользователя.

## 3. Functional validation matrix

Для каждой строки существуют `hierarchy/<ID>-static.json`, `<ID>-running.json` и `screenshots/<ID>-static-dark.png`, `<ID>-moving-dark.png` в локальном `build/blur-lab-validation/`. Для Image итоговая статическая перепроверка сохранена как `<ID>-final-static-dark.png`. Полный список результатов smoke — `analysis/{image,list,map,calibration}-smoke.json`.

| ID | Functional | Visual | Dynamic | Evidence / notes |
| --- | --- | --- | --- | --- |
| A0 | PASS | PASS AFTER FIX | PASS | Viewport больше не перекрывает controls; before/after |
| A1 | PASS | PASS | PASS | Translucent panels, без acquisition |
| A2 | PASS | PASS AFTER FIX | PASS | Repeated image; alpha=0 alignment control |
| A3 | PASS | PASS AFTER FIX | PASS | Uniform 8; исправлена начальная статическая отрисовка |
| A4 | PASS | PASS AFTER FIX | PASS | Uniform 16; наиболее показательный before/after |
| A5 | PASS | PASS AFTER FIX | PASS | Uniform 24; static retest |
| A6 | PASS | PASS AFTER FIX | PASS | Progressive 0–16, видимый переход резкости |
| A7 | PASS | PASS AFTER FIX | PASS | Progressive 8–24, static retest |
| A8 | PASS | PASS AFTER FIX | PASS | Progressive 12–24, static retest |
| A9 | PASS | PASS | PASS | Direct Uniform: размыт весь источник, foreground чёткий |
| A10 | PASS | PASS | PASS | Direct Progressive |
| A11 | PASS | PASS | PASS | Progressive 16–16, сопоставление с A4 |
| B0 | PASS | PASS | PASS | Исходная LazyColumn |
| B1 | PASS | PASS | PASS | Opaque panels |
| B2 | PASS | PASS | PASS | Translucent panels |
| B3 | PASS | PASS | PASS | Alpha=0, static ROI comparison, auto/manual scroll recording |
| B4 | PASS | PASS | PASS | GraphicsLayer + Uniform |
| B5 | PASS | PASS | PASS | GraphicsLayer + Progressive, просмотрены кадры recording |
| B6 | PASS | PASS | PASS | Uniform + 4x, без смещения/пустого прямоугольника |
| B7 | PASS | PASS | PASS | Progressive + 4x |
| C0 | PASS | PASS | PASS | Map only; requests/callbacks = 0 |
| C1 | PASS | PASS | PASS | Opaque panels, acquisition None |
| C2 | PASS | PASS | PASS | Translucent panels, acquisition None |
| C3 | PASS | PASS | PASS | Capture-only: callback, без scale/publish/draw |
| C4 | PASS | PASS | PASS | Scale-only: уменьшенный bitmap, без публикации |
| C5 | PASS AFTER FIX | PASS AFTER FIX | PASS | Исправлен stale snapshot после manual pan на Pause |
| C6 | PASS | PASS | PASS | Uniform snapshot backdrop; общий settling fix применяется и здесь |
| C7 | PASS | PASS | PASS | Progressive snapshot backdrop, pan recording |
| C8 | PASS | PASS | PASS | Idle-only, scripted motion/остановка |
| C9 | PASS | PASS | PASS | Adaptive / ≤512px policy; общий settling fix |
| D0 | PASS | PASS | PASS | Исходный moving grid |
| D1 | PASS | PASS | PASS | GraphicsLayer replay, static/dynamic alignment |
| D2 | PASS | PASS | PASS | Uniform над процедурным фоном |
| D3 | PASS | PASS | PASS | Progressive над процедурным фоном |
| D4 | PASS | PASS | PASS | Simulated delay; default Progressive и отдельные диагностические controls |

Статусы относятся к доступным сценариям на этом устройстве, а не к GPU performance или совместимости со всеми Android/GPU. Ни один из 35 пресетов не отключался. Дополнительные проверки и ограничения ниже не следует смешивать с количеством именованных пресетов.

## 4. UI and navigation

Текущий сет завершён: 6 точных Uniform radii, 12 downsampling cases, 18 Calibration cases, 14 Maps cases; все функциональные проверки этих наборов — PASS. Ранее дополнительно выполнены 15 Image motion/gradient/radius и 17 appearance cases, плюс отрицательная проверка Unavailable/Reset. Радиусы из первого continuous-slider прогона перепроверены точным набором после исправления.

Проверен реальный путь приложения → Settings → action с колбой → Lab Home → каждый из четырёх экранов. Повторные входы, Back и переходы между лабораториями работают; устаревший картографический фон в следующую сцену не переносится. Production экраны, БД и DataStore не менялись.

На всех четырёх экранах проверены выбор preset, Play/Pause/Resume, Restart, Reset, BottomSheet, Custom, Hide/Show, diagnostics и вход/выход из Benchmark mode. BottomSheet при Back может сначала перейти из expanded в partially expanded и затем закрыться — это поведение Material 3, а не дублирование destination.

Целенаправленно проверены alpha 0/1, corner radius 0/48 dp, panel height 120/240 dp, None/Top/Bottom/Both/Four panels, sampling margin и offscreen control, без полного Cartesian перебора. При некорректной комбинации Offscreen control + Progressive отображается Unavailable; Reset возвращает валидный preset. Алгоритм не подменяется другим. При минимальной высоте 120 dp foreground помещается; в Four узкие дополнительные панели ожидаемо переносят текст.

Controls расположены вне viewport. У Image было реальное рисование за границами Canvas: большой transformed image попадал под controls. Исправление — общий `clipToBounds` экспериментальной области, без уменьшения площади панелей, увеличения opacity или отключения Blur.

## 5. GraphicsLayer validation

В B3 с alpha=0 и без Blur проверены положения карточек, thumbnails и строк. В двух выбранных областях без foreground сравнение B0/B3 дало нулевую разность RGB. Это локальная проверка соответствующих ROI, а не доказательство равенства всех пикселей на любых устройствах.

Просмотрены PNG и извлечённые кадры `B3-auto-scroll` и `B5-list-scroll`. Фон внутри панелей обновляется вместе со списком, видимого систематического смещения и рекурсивной копии Sample panels не обнаружено. Выполнена также ручная прокрутка на Pause. Подтверждённый источник — одна LazyColumn и один записанный GraphicsLayer; второй список и `toImageBitmap()` для backdrop отсутствуют.

Для обычного replay оригинал и подложка используют общую запись. Изменения дочерних слоёв списка учитываются через draw-phase чтение scroll state и invalidation consumers. Foreground в запись не входит.

Детерминированная абсолютная траектория списка при Resume может заменить сделанное вручную смещение — это ожидаемое управление сценарием. Циклический переход списка к началу должен исключаться из steady-state benchmark-участков. Отдельное ожидание полного цикла до wrap и сравнение всех уровней content complexity не выполнялись; проверка списка относится к default complexity и доступным smoke/scroll сценариям.

## 6. Uniform and Progressive Blur

Подтверждены None, Uniform и Progressive, а также Direct surface и repeated backdrop. У A3–A8 выявлена проблема начальной статической отрисовки: Source size появлялся в draw, но не инвалидировал уже записанную подложку. До Play изображение под панелью могло оставаться резким. Теперь изменение размера уведомляет draw-consumers; движение для получения первого Blur не требуется. A0–A11 повторно проверены статически.

Проверены radii 0/4/8/16/24/48 и Progressive 0–16, 12–24, 16–16, 0–32, 32–0, vertical/horizontal. У continuous Slider фактическое значение после nominal tap 4 dp было 3.78 dp; введены шаг 1 dp/px и 0.01 для alpha. Это делает заданные параметры воспроизводимыми, не изменяя 35 пресетов.

A4 и A11 визуально близки при одинаковом радиусе 16 dp; pixel-perfect идентичность разных API не требовалась. Не делается предположений о том, оптимизирует ли backend constant-radius Progressive в Uniform.

Foreground остаётся отдельным чётким слоем. У A9/A10 размыт весь исходный image surface, но Sample panels не включаются в эффект. У режима Radius с неподвижным StaticImage сравнение двух снимков показало неизменный фон вне панелей и изменившуюся подложку внутри; для pan/zoom/rotation меняются обе области. Это подтверждение работы сценария, а не замер стоимости обновления эффекта.

Calibration дополнительно проверен с шестью patterns, Horizontal при 100/300/600/1200 px/s, Vertical/Combined при 1200 px/s и simulated delay 30/15/8/4/1 Hz. Это целевые сочетания, а не полный перебор. Для различимости задержки отдельно использованы Detail + None + alpha=0; default D4 с Progressive также записан с ColorBars. Просмотрены извлечённые кадры 1 Hz и default Progressive: источник движется, а sampled backdrop отличается по фазе. Это моделирование задержки входных данных, не измерение частоты рендеринга.

## 7. Downsampling and overscan

Проверены все 12 сочетаний 1x/2x/4x/8x на Image/List/Calibration с постоянными для каждого сценария screen radius, alpha=0 и sampling margin=72 dp. Фактические local surface dimensions: 1374×851 → 687×426 → 344×213 → 172×107 px, одинаковые для трёх источников. Для Bitmap input показаны размеры исходного fixture или SDK snapshot, а snapshot frame выделен отдельно. В Calibration без CPU Bitmap значение Bitmap input = 0×0 означает отсутствие такого input, а не нулевой размер viewport.

Downsampling изменяет запрашиваемые размеры effect surface и компенсирует screen radius делением на factor. Map дополнительно уменьшает CPU Bitmap; полноразмерный SDK snapshot этим не устраняется. В Direct image downsampling не реализован и явно недоступен.

Auto / 0 / 48 / 72 / 144 dp margin проверены отдельно. При нулевом margin возможен ожидаемый edge-clamp artifact; намеренное условие эксперимента не «исправлялось». При большом factor допустима потеря мелких деталей и интерполяционная мягкость даже при алгоритме None.

Логические размеры слоя не являются подтверждением физических GPU allocations. GPU profiling не выполнялся. При Auto смена radius также меняет overscan/площадь; строгие сравнения требуют fixed margin.

## 8. Google Maps pipeline

На устройстве загружаются tiles London; исходная позиция и demo route не зависят от текущего местоположения. C0–C2 не запускают snapshot effect. В C0 diagnostics подтвердил requests/callbacks = 0.

C3 получает callback без масштабирования/публикации. C4 подготавливает уменьшенный bitmap без отображения. C5 добавляет draw без Blur; C6/C7 добавляют соответствующий алгоритм. При 4x зафиксированы source 1080×1889 и frame 270×473; None при этом может выглядеть мягче оригинала из-за resampling.

До исправления C5 после manual pan на Pause сохранял старый snapshot: один request/callback, тогда как исходная карта уже сместилась. Теперь коллектор учитывает settled camera и pose последнего успешно обработанного запроса. После такой же операции callbacks увеличились с 1 до 2, screenshot соответствует остановленной карте. При неизменной позиции регулярный опрос на Pause не добавлен. Тот же механизм обслуживает завершение active fixed/adaptive capture; C8 использует idle-only события.

Во время движения расхождение асинхронного snapshot и живой карты ожидаемо. SDK не предоставляет timestamp происхождения пикселей или cancel token для отдельного snapshot. Gate остаётся занят до callback, старые callbacks не публикуют кадр в новый сценарий. Точный source pixel age и GPU duration по этим counters не выводятся.

В отдельном функциональном прогоне проверены requested rates 1/4/15/0 (as fast as possible), Idle/Vertical/Zoom/RouteReplay и adaptive + Fast; Horizontal также покрыт smoke и recording. Эти короткие запуски подтверждают доступность настроек и выполнение сценария, а не достигнутый FPS. В staged diagnostics C3 имел callbacks без frame, C4 — frame 270×473 без effect surface, C7 — frame 270×473 и surface 344×213, C9 — capped frame 293×512. Ошибки callback в этих выборках: 0; разность requests/callbacks на один допустима при ещё выполняющемся запросе.

## 9. Baseline audit

| Baseline | Что действительно исключено | Что остаётся |
| --- | --- | --- |
| A0 | Experimental acquisition/replay, Blur modifier, RenderEffect, дополнительные Bitmap для Blur | Локальный image fixture и выбранное движение |
| B0 | GraphicsLayer.record/replay для backdrop и Blur | Одна LazyColumn, её обычные internal layers, fixture thumbnails |
| C0 | MapEffect snapshot requests, buffer/scale/publish/replay/Blur | Google Maps renderer, demo polyline и camera motion |
| D0 | Layer capture/replay и Blur | Прямое рисование процедурного pattern и clock |

По исходному коду diagnostics timer не создаётся при diagnostics=false. Старые сценарии отменяются при смене preset/generation или удалении destination; clock/capture/diagnostic work ограничены RESUMED. Дополнительная проверка background/resume на устройстве исключена пользователем. Общий clip viewport и внутренние Material/Maps layers не удалялись: это необходимая инфраструктура, не experimental capture.

Потенциальные confounders будущих измерений: Auto margin меняет площадь вместе с radius; factor >1 добавляет offscreen/composite; alpha=1 полностью скрывает эффект и может позволить renderer culling; None + приобретённая подложка отличается от полного baseline None acquisition; Maps tiles/network/cache недетерминированы; C9 одновременно меняет cap и adaptive policy; подготовительный snapshot входит в session counters; D4 меняет sampled time, а не actual draw frequency; list wrap отличается от steady state. R8 сейчас выключен, как в Phase 1, и не включался в ходе функциональной проверки.

## 10. Automation readiness

Через Android CLI / UiAutomator hierarchy реально доступны raw resource IDs `blur_lab_home`, `blur_lab_{image,list,map,calibration}`, `blur_lab_ready`, `blur_lab_running`, `blur_lab_start`, `blur_lab_stop` и `blur_lab_preset_<ID>`. Popup не наследовал `testTagsAsResourceId`; это исправлено в корнях preset/choice popup и Settings sheet.

Добавлены IDs для Restart, Reset, Settings, Presets, Hide, Show и Benchmark. Прозрачный Start/Stop в скрытом режиме имеет clickable semantics и bounds 126×126 px, что соответствует 48 dp при текущей density. На всех четырёх экранах реально выполнены Start → running → Stop и возврат управления.

Размер из onSizeChanged во всех режимах — 1080×1889, origin из LayoutCoordinates — (0,388), hardware=true. Accessibility rectangle при visible controls начинается с y=389, при скрытых — с y=388; это не изменение реального layout. Поэтому сравнение выполняется по явным read-only viewport/origin semantics, а не только rounded accessibility bounds. Geometry не менялась ради обхода проверки.

Пример будущей последовательности (без выполнения Macrobenchmark сейчас):

```kotlin
// Raw Compose tag: By.res("blur_lab_ready"), без package:id/ префикса.
// Открыть приложение → Settings → Lab → нужный экран.
// Выбрать blur_lab_presets → blur_lab_preset_A4.
// Дождаться ready внутри нужного screen root, затем открыть Benchmark.
// Ещё раз дождаться ready и проверить viewport/origin.
device.findObject(By.res("blur_lab_start")).click()
device.wait(Until.hasObject(By.res("blur_lab_running")), timeout)
// Измеряемый участок появится только в Phase 2.
device.findObject(By.res("blur_lab_stop")).click()
```

ready подтверждает подготовку image/map/обязательного snapshot stage, но не является presentation fence или гарантией прогрева всех Maps tiles. Диагностический overlay в Benchmark отсутствует; renderer общий с Interactive. Реальный non-debuggable benchmark APK на телефон не устанавливался: в этой фазе устанавливался только разрешённый debug APK.

## 11. Defects and fixes

| ID | Severity | Symptom / root cause | Fix | Retest |
| --- | --- | --- | --- | --- |
| F01 | Medium | Image draw выходил за viewport под controls | Clip всей экспериментальной области | A0/A2 before/after, далее все Image static |
| F02 | Medium | Preset tags отсутствовали в popup hierarchy | Локальный testTagsAsResourceId + стабильные action/control IDs | Popup selectors и Benchmark protocol четырёх экранов |
| F03 | High для валидности стенда | Статический backdrop не рисовался/не размывался до движения; source size присваивался без invalidation | Уведомление replay consumers при первом/изменившемся размере | A3–A8 static before/after; A0–A11 static retest |
| F04 | Medium | C5 сохранял старую карту после manual pan на Pause | Event-driven settled capture и tracking last request pose | C5 before/after, counters 1→2 без таймерного опроса |
| F05 | Low | None показывал настроенные radii как effective; Image bitmap dimensions отсутствовали | Разделены configured/effective, bitmap input/snapshot frame/local surface, viewport/hardware metadata | Runtime diagnostics и controls protocol |
| F06 | Validation gap | Detail labels повторялись mod 8 и могли маскировать simulated delay | Абсолютные world-cell labels; обычные periodic patterns сохранены | Отдельные Detail delay controls, без изменения default Blur |
| F07 | Low / reproducibility | Tap «4 dp» давал 3.78 на continuous Slider | Шаг 1 dp/px и 0.01 alpha | Точные values и крайние положения Slider |

Изменения не маскируют эффект opacity, подменой алгоритма, снижением motion speed/площади, отключением пресетов или suppressions. Alpha=0 и None использовались как явно выбранные диагностические controls, а не как исправление Blur.

Операционные ограничения: сразу после `install -r` Android 17 кратковременно показывал PackageUpdateActivity — проверки откладывались до возвращения целевого Activity. Один вызов Android CLI hierarchy завершился timeout; повтор успешно выполнился без изменения приложения, причина timeout не установлена. Эти попытки не считались подтверждением visual PASS. Содержимое посторонних приложений не сохранялось.

## 12. Evidence index

Все пути ниже локальные, относительно `build/blur-lab-validation/`; binaries/runtime logs не входят в Git. PNG обрезаны по system bars и Samsung Edge handle; recordings сохранялись cropped через pipe, без записи полного экрана в Gallery.

| Evidence | Что подтверждает / просмотр |
| --- | --- |
| `screenshots/A0-before-fix-controls-overlap-dark.png`, `A0-after-fix-dark.png` | Просмотрены: исправление viewport clipping |
| `screenshots/A4-before-fix-static-blur-missing.png`, `A4-after-fix-static-dark.png` | Просмотрены: Blur появился без Play |
| `analysis/image-final-contact-1.png`, `image-final-contact-2.png` | Просмотрены итоговые static A0–A11 |
| `analysis/image-motion-observation.json` | Pixel change: pan/zoom/rotation меняют фон и panel; Radius меняет только panel |
| `screenshots/B3-alignment-alpha0-dark.png`, `analysis/B3-static-alignment.json` | Просмотр/ROI comparison B0–B3 |
| `recordings/B3-auto-scroll.mp4`, `analysis/B3-auto-scroll-frame1.png`, `frame5.png` | Просмотрены извлечённые кадры динамического replay |
| `recordings/B5-list-scroll.mp4`, `analysis/B5-list-scroll-frame3.png` | Просмотрен moving Progressive backdrop |
| `analysis/list-progress-contact.png`, `list-blur-contact.png` | Просмотрены B0–B7 static/moving |
| `screenshots/C5-after-manual-pan-before-fix.png`, `C5-after-fix-settled-alpha0.png` | Просмотрены: stale frame и исправление |
| `screenshots/C5-stale-diagnostics.png`, `C5-after-fix-diagnostics.png` | Snapshot counters до/после |
| `screenshots/C0-baseline-diagnostics.png` | Нулевые requests/callbacks |
| `recordings/C7-map-pan.mp4` | Короткий pan для визуальной диагностики, без FPS оценки |
| `analysis/final-targeted-contact.png` | Просмотрены C7 frames 1/3, C8/C9 static, D1 alignment, 8x downsampling, horizontal gradient, Uniform 48 и D4 delay controls |
| `analysis/appearance-contact.png` | Просмотрены крайние geometry/margin, Four, forced offscreen и Unavailable |
| `recordings/D4-delay-1hz-control.mp4`, `D4-delay-4hz-control.mp4`, `D4-default-progressive-delay.mp4` | Сохранены короткие recordings; просмотрены извлечённые 1 Hz frames 1/3 и default frame 3, без утверждения о просмотре всех кадров |
| `analysis/calibration-static-contact.png` | Просмотрены D0–D4 static |
| `analysis/controls.json`, `hierarchy/*-benchmark*` | Реальные selectors, hardware, viewport/origin и hidden Start |
| `analysis/parameters-*.json`, соответствующие screenshots/hierarchy | Целевые настройки и их фактические значения |

Самостоятельно анализировались перечисленные PNG/contact sheets и извлечённые frames; не утверждается, что каждый кадр каждого видео просмотрен. Сравнение отдельных frames не доказывает отсутствие любой задержки или jank.

## 13. Build and verification

Использованы обычные Gradle build/lint/host test tasks. Команда финального прогона:

```powershell
$env:JAVA_HOME = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
.\gradlew.bat --gradle-user-home .gradle assembleDebug assembleRelease `
  :app:assembleBenchmark lint lintRelease lintBenchmark `
  :app:testDebugUnitTest --rerun :ui:testDebugUnitTest --rerun `
  :data:testDebugUnitTest --rerun --continue --stacktrace --console plain
git diff HEAD --check
```

Финальный прогон текущего дерева: `logs/final-verification.log`, **BUILD SUCCESSFUL in 59s**, 399 actionable tasks: 62 executed, 337 up-to-date. Собраны Debug, Release и Benchmark, выполнены lint/lintRelease/lintBenchmark. Все **31 host tests** выполнены повторно: failures=0, errors=0, skipped=0. Ранее после основных исправлений также прошёл полный прогон `verification-fix3.log`.

Изоляция variant проверена по UI runtime classes.jar: debug/benchmark содержат по 76 lab classes, release — 0. В merged benchmark manifest debuggable отсутствует (false). Финальный debug APK с исправлениями установлен; приложение оставлено на Lab Home. Настройка System default сохранена.

Runtime Logcat собирался только по PID исследуемого приложения, с редактированием Maps keys до сохранения/вывода. Crash/ANR/IllegalStateException в просмотренных app logs не обнаружены, включая финальный `logs/app-warnings-final.txt`. Это не заменяет отдельную lifecycle-проверку. Диагностические counters использовались для работоспособности pipeline, не для оценки производительности.

Debug lint: app — 42 warnings, ui — 3, data — 0; errors=0, замечаний по blurLab=0. Остаются рекомендации новых зависимостей/AGP, OldTargetApi, UnusedResources, VectorPath/VectorRaster и non-lambda offset в production ParcelMapScreen. Компилятор также сообщает существующий deprecated `androidx.tracing.trace` в `BlurLabRuntime.kt:45`, рекомендуя `androidx.tracing.Trace`; вызов tracing в этой фазе не менялся. Предупреждения не подавлялись; minSdk/targetSdk и зависимости не обновлялись. Landscape, старые API/GPU и физические GPU allocations на этом этапе не проверялись; дополнительные light/lifecycle проверки исключены пользователем.

## 14. Changes summary

Изменения Phase 1.5 относительно чистого исходного commit:

- `BlurLabRendering.kt` — initial size invalidation статического backdrop.
- `BlurLabMap.kt` — snapshot после settled camera / Pause без постоянного polling.
- `BlurLabScreen.kt` — viewport clip, runtime geometry/hardware metadata, action/diagnostic tags, точные подписи effective radius и bitmap dimensions.
- `BlurLabSettings.kt` — semantics roots popup/sheet, control IDs и воспроизводимые Slider steps.
- `BlurLabRuntime.kt` — раздельные подписи bitmap input, snapshot frame и local effect surface.
- `BlurLabScenes.kt` — непериодические world-cell labels в Detail pattern.
- `docs/blur-lab-device-validation.md` — этот отчёт.

Production Blur, бизнес-логика, навигационные routes, project dependencies и Gradle variants не изменены. Временные scripts, screenshots, recordings и logs находятся в игнорируемом build и не входят в статистику source changes. Kotlin: **6 изменённых файлов, +77/−27 строк**. Новый MD-отчёт: +268 строк. Всего **7 файлов, +345/−27 строк**, включая документ. Commit/push не выполнялись.

## 15. Phase 2 readiness

| Направление | Статус | Основание / ограничения |
| --- | --- | --- |
| Image Lab | READY WITH LIMITATIONS | Static initialization исправлена; алгоритмы/движение подтверждены на одном GPU, без performance выводов |
| Compose List Lab | READY WITH LIMITATIONS | Динамический replay подтверждён; wrap и content complexity необходимо отделять от steady-state измерений |
| Google Maps Lab | READY WITH LIMITATIONS | Stages работают, settled snapshot исправлен; остаются SDK/network/source timestamp ограничения |
| Calibration Lab | READY WITH LIMITATIONS | Shared layer/blur и Detail controls доступны; periodic pattern может маскировать фазу |
| Macrobenchmark automation | READY WITH LIMITATIONS | Tags/protocol/geometry проверены в debug; benchmark APK runtime/profileable/R8/модуль относятся к следующему этапу |

Перед реальными замерами нужны отдельное разрешение Phase 2, non-debuggable/profileable setup, согласованные R8/compilation/profile settings, Macrobenchmark-модуль, прогрев ресурсов/Maps tiles и фиксация geometry/theme/density. Сравнивать replay / forced offscreen / Blur следует с одинаковым fixed margin, размерами и source motion; полезно оформить эти уже доступные Custom configurations именованными presets на следующем этапе, не расширяя текущую матрицу автоматически.

Рекомендуемые дальнейшие эксперименты: controlled area/radius/factor sweep, реальные GPU surfaces, Uniform 16 vs constant Progressive 16–16, source record/replay отдельно от effect, фиксированные и адаптивные Maps requests при одинаковых bitmap dimensions. Ни один из этих performance-экспериментов в Phase 1.5 не запускался.

# Compose Blur Lab — Phase 2: автономный Macrobenchmark

## Статус и границы

Реализован автономный launcher PowerShell → Python → Gradle/ADB → AndroidX Macrobenchmark → локальный анализ.
AI, MCP, облачные LLM API, Android Studio и профайлер для запуска не нужны.
Production Blur, бизнес-логика, minSdk=24, targetSdk=36 и интерактивные 35 пресетов сохранены.
В этой фазе выполнен только технический SMOKE A4/B5/C7, по одной валидной итерации; полный suite не запускался.
Commit/push не выполнялись.

## Архитектура и сборка

- `run-blur-benchmark.ps1` — интерфейс PowerShell, параметры без абсолютных пользовательских путей.
- `tools/blur-benchmark/run.py` — preflight, блокировка одновременных suite, сборка, безопасная установка, seeded round-robin, checkpoint и восстановление APK.
- `:macrobenchmark` — `com.android.test`, встроенный Kotlin AGP 9.3.3, JVM 11, compileSdk 37.1. Собственный minSdk=33 ограничивает только инструмент, не приложение.
- `app/src/benchmark/.../BlurBenchmarkActivity.kt` — отдельный вход только benchmark-варианта в тот же `BlurLabScreen`. Не открывает пользовательские маршруты и не записывает настройки темы.
- `LabBenchmarkSession` — конфигурация, маркеры и bounded primitive buffers; второго renderer нет.
- `analyze_results.py`, `generate_report.py`, `analyze_traces.py` — JSON/CSV/Markdown и необязательный PerfettoSQL.

Benchmark APK наследует release: `debuggable=false`, debug signing, R8=false без изменения production R8.
Только в benchmark manifest добавлен `<profileable android:shell="true"/>`.
Instrumentation — **self-instrumenting**, отдельный процесс/пакет `com.yavin.parcelonmap.macrobenchmark`, измеряемый пакет — `com.yavin.parcelonmap`.
Launcher проверяет merged manifests и подписи до установки. Варианты `:ui` согласованы: debug/benchmark включают Lab, production release исключает его.

Новые зависимости только в test-модуле: Macrobenchmark **1.5.0**, UI Automator **2.4.1**, AndroidX Test runner **1.7.0** и существующий AndroidX JUnit **1.3.0**. Управление версиями — существующий Version Catalog.
Основание: [релизы Benchmark](https://developer.android.com/jetpack/androidx/releases/benchmark), [стабильные AndroidX](https://developer.android.com/jetpack/androidx/versions/stable-channel), [устройство Macrobenchmark-модуля](https://developer.android.com/topic/performance/benchmarking/macrobenchmark-overview).

## Окружение

Windows PowerShell, Python 3.10+ (только standard library), Git, Android SDK с platform-tools/build-tools/platform 37.1 и подходящий JDK через `JAVA_HOME` или PATH.
Gradle Wrapper и настройки toolchain проекта используются без глобального Gradle. Кэш — существующий `.gradle` проекта.
На Windows preflight вызывает Java по `JAVA_HOME/bin/java.exe`, чтобы устаревший java.exe раньше в PATH не мешал работе.
ADB берётся из ANDROID_HOME / ANDROID_SDK_ROOT / sdk.dir / PATH. Java/SDK/serial пользователя не зашиты в код.
Нужно не менее 3 GiB свободного места; объём traces может потребовать больше.

Телефон: физический, API 33+, USB debugging разрешён, экран разблокирован, portrait. В smoke использован SM-S918B / API 37.
Карта использует существующий Maps key и London demo; Google Cloud restrictions, аккаунты, billing и GPS не меняются.
При нескольких устройствах обязательно указать `-DeviceSerial`.
Системные density, rotation lock, refresh rate, animation scales и безопасность автоматически не меняются.

## Команды

Из корня проекта, в PowerShell:

```powershell
# Полный автономный suite: 12 сценариев × 3 итерации
.\run-blur-benchmark.ps1

# Только технический smoke: A4/B5/C7, 1 итерация, warmup 2 s, measurement 4 s
.\run-blur-benchmark.ps1 -Smoke

.\run-blur-benchmark.ps1 -Group Image
.\run-blur-benchmark.ps1 -Group List
.\run-blur-benchmark.ps1 -Group Maps
.\run-blur-benchmark.ps1 -Scenarios A4,A11,B5
.\run-blur-benchmark.ps1 -Iterations 5 -DurationSeconds 20 -WarmupSeconds 5
.\run-blur-benchmark.ps1 -DeviceSerial <serial>

# Optional control, вне default suite
.\run-blur-benchmark.ps1 -Scenarios A2_OFFSCREEN

# Последний сохранённый run либо точный путь
.\run-blur-benchmark.ps1 -Resume
.\run-blur-benchmark.ps1 -Resume -RunDirectory build/blur-benchmark/<run-id>
.\run-blur-benchmark.ps1 -AnalyzeOnly -RunDirectory build/blur-benchmark/<run-id>

# Необязательный современный официальный Trace Processor executable/wrapper
.\run-blur-benchmark.ps1 -AnalyzeOnly -RunDirectory build/blur-benchmark/<run-id> -TraceProcessor <path>
```

Полный запуск: минимум 5 s прогрева, по умолчанию 15 s измерения, 3 итерации. Maps предварительно проходит траекторию `max(warmup, measurement)` секунд, затем сбрасывается.
Допустимые duration: 3–60 s, warmup: 2–60 s; full требует warmup≥5 s. Smoke ограничен A4/B5/C7, одной итерацией и 3–5 s измерения; расширить его полной матрицей случайно нельзя.
Порядок детерминированный, `-Seed 42` по умолчанию: внутри каждого круга сценарии перемешиваются, следующая итерация начинается после всех сценариев круга.
Одна instrumentation invocation = одна итерация. APK не переустанавливаются между итерациями, но `CompilationMode.Full()` повторяется на каждой invocation; это явная цена checkpoint/interleaving, вне измерения.
Оценка полного suite — **20–60 минут** плюс первая загрузка зависимостей, в зависимости от dex compilation, Maps, USB, thermal cooldown и Trace Processor. Это оценка, полный run не измерялся.

## Матрица и контроль условий

| Группа | Default scenarios | Различия |
|---|---|---|
| Image | A2, A4, A11, A8 | repeated None; Uniform 16; Progressive 16–16; Progressive 12–24 |
| List | B2, B3, B5, B7 | translucent; layer replay; Progressive; Progressive + effect 4x |
| Maps | C2, C3, C5, C7 | translucent; capture; CPU scale + publish/draw; дополнительно Progressive |

Benchmark-конфигурации отдельны от интерактивных: две панели 180 dp, corner 24 dp, alpha 0.68, **fixed margin 72 dp**, Normal speed, diagnostics/tracing overlays выключены, тема Dark с dynamicColor=false.
В Image один подготовленный fixture, одинаковый детерминированный horizontal pan без декодирования в capture.
В List одна исходная LazyColumn, Normal complexity, неизменные строки и размеры, 100 px/s, сброс в item 0. При duration≤60 s и обычной Android density измерение далеко от wrap 180 строк; ручные gestures не используются.
В Maps одна London route/zoom 14/horizontal trajectory. C3/C5/C7: fixed request 4 Hz, adaptive=false, idleOnly=false.

Отдельный `snapshotDownsample` разделяет CPU Bitmap processing и effect surface: C5/C7 имеют CPU factor 4, effect factor 1; у C3 CPU processing отсутствует. B7 уменьшает только effect surface.
При исходном snapshot 1080×1889 C7 реально получил bitmap 270×473 и local effect surface 1374×851. Интерактивное значение `snapshotDownsample=0` сохраняет прежний shared-factor подход.
C3 benchmark оставляет те же две translucent панели; интерактивный C3 по-прежнему скрывает панели. В C3 нет scale/publish/replay; C5 и C7 имеют одинаковые policy и bitmap dimensions.
Requested preset и подготовленная benchmark-конфигурация сохраняются в `prepared.json`, effective config — в `session.json`; root run-config хранит набор/длительности/compilation и APK hashes.
Перед capture проверяются ready, hardware, algorithm, размеры, fixed margin, alpha, complexity, motion и factors. Геометрия берётся из runtime LayoutCoordinates, не из hardcoded размеров устройства.
В smoke viewport=1080×1889, панели=996×473, effect=1374×851 px. Это логические local размеры, не физические GPU allocations.

## Протокол одной итерации

1. Compilation Full, открыть benchmark Activity с scenario extra.
2. Дождаться `blur_lab_ready`, проверить конфигурацию, прогреть движение.
3. Pause → reset → дождаться нового ready и нулевой motion time; исходный snapshot вне измерения.
4. Arm, Start через существующий `blur_lab_start`, дождаться `blur_lab_running`.
5. Выполнить автоматическое движение, Stop через `blur_lab_stop`.
6. После остановки получить один bounded primitive Bundle через ordered IPC в instrumentation process.
7. После возврата Macrobenchmark сериализовать JSON, записать artifacts, pull и обработать на host.

Подготовка/декодирование/навигация/прогрев/export/анализ вне measured movement.
`BlurLab.warmup` и `BlurLab.measurement` — async trace sections; таймеры основаны на elapsedRealtimeNanos.
Стандартный FrameTimingMetric охватывает measureBlock, поэтому включает несколько управляющих start/stop/IPC кадров. JSON и disk I/O туда не включены. Точное app motion window выделено marker, но оно не является presentation fence первого/последнего кадра.
Macrobenchmark может остановить target после measureRepeated: поэтому финальные данные копируются через IPC до возврата, а не читаются поздним broadcast из уже остановленного процесса.
На кадр нет JSON, файлового I/O, Logcat, overlays, screenshots, PixelCopy или recomposition tracing. Snapshot samples — предварительно выделенные primitive buffers на 4096 запросов; overflow инвалидирует итерацию.

## Checkpoint, ошибки и Resume

Состояния: PENDING, RUNNING, COMPLETED, FAILED, INVALID. Checkpoint сохраняется перед work и после получения/проверки artifacts.
Граница восстановления — **одна завершённая invocation Macrobenchmark**, здесь ровно одна итерация. Внутри незавершённой invocation продолжение невозможно.
Resume пропускает COMPLETED, повторяет FAILED/INVALID/RUNNING/PENDING в новых `attemptN` каталогах, не перезаписывая предыдущие raw данные.
Совместимость включает source fingerprint/Git dirty metadata, device identity, APK hashes, compilation mode, scenarios, iterations, duration, warmup и seed. Несовместимые результаты не объединяются; при изменениях начать новый run.
Source fingerprint включает исходники, scripts и документацию, поэтому редактирование отчёта после smoke тоже запрещает Resume этой старой серии. AnalyzeOnly не требует совпадения текущих исходников: он обрабатывает сохранённую серию отдельно.
При отключении USB восстановление APK может потребовать повторного подключения. Состояние и путь backup — `installation.json`; команда ручного восстановления: `adb -s <serial> install -r <run>/original-app.apk`.
После падения terminal/machine сначала проверить, не осталась ли instrumentation активной; `adb -s <serial> shell am force-stop com.yavin.parcelonmap.macrobenchmark`, затем Resume. Это только собственный test-пакет.
Никаких `uninstall`, `pm clear`, factory reset или Gradle connected-install задач launcher не использует. Старый base.apk сохраняется, подпись сверяется apksigner; split install/signature mismatch блокируют установку. В finally исходный APK восстанавливается через install -r.
Прерванные/невалидные итерации не объявляются успешными. Независимые сценарии продолжаются после локального сбоя; ненулевой итоговый exit code при FAILED/INVALID или критическом preflight.

## Каталог и форматы

`build/blur-benchmark/<UTC-run-id>/` исключён из Git:

```text
run-config.json, device-info.json, progress.json, installation.json
benchmark-results.json, benchmark-report.md
benchmark-summary.csv, benchmark-iterations.csv, snapshot-summary.csv
raw/<order-scenario-iteration-attempt>/
    prepared.json, session.json, *benchmarkData.json, *.perfetto-trace
    device-before.json, device-after.json
trace-analysis.json, trace-analysis/ (SQL, CSV, tool logs)
logs/ (Gradle, instrumentation, install/restore)
original-app.apk (только для восстановления)
```

Raw Macrobenchmark JSON сохраняется без изменений. Schema обработанных данных: [`results.schema.json`](../tools/blur-benchmark/results.schema.json), schemaVersion=1.
`iterations[]`: scenarioId, iteration, status, durationMs, requested/effective config, metrics, snapshot, warnings, qualityWarnings, provenance, artifact directory.
Каждый optional numeric metric — null при недоступности; CSV — пустая ячейка, Markdown — unavailable. Нулевые значения сохраняются как нули.
Raw per-frame arrays находятся в sampledMetrics.runs[0] установленной версии Macrobenchmark; строгий parser требует ровно один результат/одну итерацию.
`-DiscardNewTraces` явно удаляет только вновь скопированные host traces текущих work. Старые artifacts и device-копии автоматически не удаляются; освобождать их нужно отдельно. Без флага traces сохраняются.

## Метрики, формулы и агрегация

| Метрика | Источник и смысл |
|---|---|
| CPU frame P50/P90/P95/P99 | FrameTimingMetric `frameDurationCpuMs`; CPU production, не GPU/end-to-end latency |
| Overrun P50/P90/P95/P99 | `frameOverrunMs`; отрицательные значения — запас до deadline |
| Frame count | Число CPU samples, не количество кадров карты и не presented FPS |
| Deadline overrun % / max | `100 * count(overrun>0)/count(overrun)` и max; это не все виды jank |
| Callback / published Hz | Соответствующие события внутри app window / длительность window |
| Request CPU duration | Синхронный `GoogleMap.snapshot` call, не GPU/callback latency |
| Callback latency | callbackNs − requestNs одного snapshot ID |
| Scale duration | scaleEndNs − scaleStartNs, включает worker dispatch/возврат в capture coroutine |
| Publication latency | publishedNs − callbackNs; включает processing, не только присваивание |
| Request-to-first-draw | firstDrawNs − requestNs; первый draw-командный вызов двух панелей для ID, не pixel age/display latency |

Latencies: count, median, P95, maximum. Повторный draw того же bitmap не создаёт новый sample. Запросы до конца window с поздним/отсутствующим callback остаются boundaryIncomplete; поздние endpoints не входят в in-window distributions. Невалидный порядок endpoints и дубли IDs отбраковываются с явным invalidSamples, raw сохраняется.
Percentile: сортировка, линейная интерполяция позиции `(n−1)*p/100`. Across iterations — **медиана одноимённых per-iteration percentiles**, плюс min/max. Это не percentile объединённых кадров и не среднее percentiles.
Outliers автоматически не удаляются. Три итерации не дают основания заявлять статистическую значимость.

Автоматические пары: A4/A2, A11/A4, A8/A11; B3/B2, B5/B3, B7/B5; C3/C2, C5/C3, C7/C5, C7/C2.
Разница — observed incremental overhead комплексного сценария, не точная стоимость отдельной GPU-команды. Абсолютная разница ms; относительная — `100*(value−baseline)/baseline` только для положительного baseline и неотрицательного value. Для отрицательного overrun/нулевого baseline процента нет.
Геометрия/конфигурация проверяются, допустимые intentional differences заданы отдельно для каждой пары. SMOKE comparisons всегда отключены. Jank/FPS differences null, пока нет достоверного источника этих метрик.

## Perfetto, GPU и Maps

[Официальный Trace Processor](https://perfetto.dev/docs/analysis/trace-processor) необязателен. Указать `-TraceProcessor <exe-or-wrapper>` либо положить современный `trace_processor` в PATH; глобальные Python packages не нужны.
Если отсутствует, основное JSON/CSV/Markdown работает, trace-analysis=UNAVAILABLE. Установленные Android skills могут предоставить pinned wrapper, но инструмент от skills не зависит.
Каждая трасса загружается один раз в отдельную временную named session, SQL выполняется через remote; проверяются таблицы и PRAGMA table_info. Сессия закрывается, SQL/CSV сохраняются.
Анализ включает Actual/Expected FrameTimeline, группировку process/surface/jank_type, UI/RenderThread running time в window, trace stats и наличие GPU counter tracks.
Несколько surfaces не суммируются в один app FPS. В smoke подтверждена VRI поверхность приложения; отдельное полноценное presentation-покрытие Maps не подтверждено. Compose frame rate нельзя называть Maps renderer FPS.
GPU Memory/GPU completion и частично gpufreq tracks обнаружены, но причинная привязка к эффекту и поддерживаемые per-frame GPU durations не установлены. GPU duration/utilization/physical allocations и presented FPS оставлены unavailable. Дополнительный FrameMetrics listener ради smoke не добавлялся.
В smoke traces есть `power_rail_empty_packet` severity=error. Он сохраняется как quality warning: power measurements не используются, это не доказательство потери FrameTiming. Stats severity=data_loss инвалидируют измерение.
onMapLoaded не гарантирует готовность всех tiles на траектории; полный suite делает предварительный проход. SDK не сообщает timestamp пикселей. Ошибки snapshot, отсутствие измеренных successful callbacks или source readiness дают INVALID для конкретной итерации, остальные сценарии продолжаются.

## Thermal / display и качество

До/после каждой work сохраняются модель/API/build, resolution, density, фактическая orientation, display mode, reported renderFrameRate, battery/charging и thermal status.
Это дискретные samples, не непрерывная запись частоты. RenderFrameRate из dumpsys — системная metadata, не представленная частота кадров карты. В первоначальном smoke parser этого поля вернул unavailable на API 37; формат затем исправлен для следующих запусков, старые данные не дополнялись выдуманными значениями.
Температура батареи — из `dumpsys battery`, десятые доли °C, не CPU/GPU. При thermal≥3 (SEVERE) — cooldown до 5 минут с локальным ожиданием; при невозможности продолжить — ошибка. Если severe обнаружен после измерения — INVALID. Unknown thermal и изменение reported rate отмечаются отдельно.
Геометрия, аппаратное ускорение, обязательные frame samples, window duration, snapshot failures и buffer overflow проверяются при анализе. Data quality limitations явно отделены от обязательной валидности.

## Фактическая проверка Phase 2

Успешный SMOKE: `build/blur-benchmark/20261220T131312-07da04/`.
Порядок seed=42: B5 → A4 → C7. По одной COMPLETED итерации; реальные Macrobenchmark JSON, 3 Perfetto traces, CSV/Markdown и custom snapshot samples сохранены.
CPU samples: B5 498, A4 492, C7 226. Это количество samples, **не сравнение производительности**. C7: 17 measured requests / 17 callbacks, failures=0; подготовительный snapshot исключён.
Все три трассы обработаны Trace Processor, в каждой один завершённый measurement marker. GPU/presentation metrics unavailable по указанным выше причинам.
Предыдущие попытки сохранены отдельно: первая упала на EACCES shell-owned artifacts до измерений; следующая имела реальные frame traces, но INVALID из-за позднего экспорта после возврата Macrobenchmark. После исправления IPC выполнен разрешённый retest. Успешные сценарии после этого не повторялись.
Исходный APK восстановлен, installation.json подтверждает originalRestored=true / dataCleared=false; отдельная проверка установленного base.apk подтвердила побайтовое совпадение с исходным backup. Пользовательские данные не очищались; тесты/launcher не выполняли uninstall или pm clear.

Host-проверки: Debug/Release/Benchmark и macrobenchmark APK, lint — успешно; 31 JUnit test и 17 Python tests, failures/errors/skipped=0. Финальный Gradle: BUILD SUCCESSFUL in 38s, 432 tasks. Логи: `build/blur-lab-validation/logs/phase2-verification-final.log` и `phase2-final-check.log`. Release UI jar: lab classes=0, debug/benchmark=81; merged manifests подтверждены. Git diff --check проходит; production paths не менялись. Статистика относительно HEAD: 24 файла, +1537/−7 строк, включая новые файлы и этот документ.
Python tests: `python -m unittest discover -s tools/blur-benchmark/tests -v`. Все fixtures в этих тестах явно synthetic; они не используются как результаты устройства.
Остаются прежние deprecations/warnings, рекомендации обновления зависимостей и ожидаемый lint UnusedAttribute для profileable shell ниже API 29; benchmark-runner требует API 33+, приложение minSdk не повышалось. Suppressions/disable tests не добавлялись.

## Что передать для дальнейшего анализа

Достаточно `benchmark-report.md`, `benchmark-summary.csv`, `benchmark-iterations.csv`, `snapshot-summary.csv`, `run-config.json`, `device-info.json`, `progress.json`, `trace-analysis.json` и при необходимости `benchmark-results.json`.
Полные traces и соответствующий raw JSON нужны только для точечного разбора. Не передавать `original-app.apk`: он нужен для восстановления и может содержать Maps key. Runtime artifacts в Git не добавляются.
Следующий шаг пользователя — изучить инфраструктуру и самостоятельно выполнить полный suite. Категоричных выводов о скорости алгоритмов из этой фазы нет.

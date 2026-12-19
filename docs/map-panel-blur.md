# Blur панелей карты

Объяснение устройства панелей и сравнение с обычной прозрачностью — в [отдельном документе](map-panel-blur-explained.md).

В `ParcelMapScreen` размывается фон верхней панели и карточки статуса; в `RouteBuilderScreen` — верхней панели и нижней панели действий. Текст и кнопки остаются отдельным чётким слоем. Поверх размытия рисуется заливка темы с alpha 0.68. В тёмной теме она немного светлее: `lerp(surface, surfaceContainerHigh, 0.35f)`; основной текст панели белый для контраста. Светлая тема сохраняет `surface` / `onSurface`. Первоначальная alpha 0.88 почти скрывала эффект и была уменьшена после проверки на устройстве с API 37.

`MapPanelSurface` использует Progressive Blur из существующего Compose 1.13.1. Google Maps рисуется отдельно от обычного Compose-контента, поэтому источником фона служит `GoogleMap.snapshot`, а не захват composable. Один уменьшенный снимок карты разделяется между панелями; его координаты совмещаются с экраном через bounds в корневой системе координат. Снимки не сохраняются и не отправляются наружу.

`MapPanelBackdropEffect` обновляет фон и при движении камеры, и при replay. Предыдущий кадр остаётся видимым до получения следующего, без переключения на непрозрачную заливку. Изменения камеры/маршрута объединяются через `conflate`: захваты выполняются последовательно, очередь не накапливается. Интервал между началами захвата не меньше 250 мс (до 4 fps), а при дорогом захвате автоматически увеличивается вплоть до секунды. Статичная карта не опрашивается по таймеру.

SDK получает переиспользуемый полноразмерный mutable bitmap. Для отображения создаётся отдельный уменьшенный кадр до 512 px по длинной стороне на `Dispatchers.Default`; SDK не перезаписывает bitmap, который сейчас рисует Compose. Один кадр разделяют все панели экрана. Обновления кадра наблюдаются в draw-фазе, без рекомпозиции текста и кнопок. Захват работает только при `Lifecycle.State.RESUMED`, а при уходе приложения в фон приостанавливается. Для этого `:ui` явно подключает уже используемый в `:app` `lifecycle-runtime-compose` 2.10.0.

Fallback используется на Android ниже 13/API 33, без hardware acceleration, в Preview, до первого готового snapshot и при несовпадении размера кадра с картой после изменения layout. При неудачном обновлении сохраняется предыдущий пригодный кадр. Скругления панелей и читаемый фон сохраняются. `minSdk = 24` и `targetSdk = 36` не менялись; новых версий библиотек не добавлено.

## Проверка обновляемого Blur

Сборки debug/release, unit tests UI/data и Lint debug/release пройдены. При первоначальной проверке полного набора падал один host-тест DataStore на Windows; затем он [исправлен без отключения проверок](datastore-windows-tests.md), и все 25 unit tests вместе с инструментальным тестом прошли. Логи этапа Blur — `build/map-blur-live-verification.log`, `build/map-blur-live-build-tests.log`, `build/map-blur-live-unit-tests.log`; полный финальный прогон — `build/full-verification-before-push.log`. Визуально проверен replay на SM-S918B / API 37 в обеих темах; выбранная до проверки светлая тема восстановлена. Финальная debug-сборка установлена с сохранением данных.

Четыре локальные 12-секундные Perfetto-трассы получены официальным `record_android_trace` по навыку `android-profiler`. Сравнивались release APK с одинаковой конфигурацией проекта (R8 в проекте выключен), один маршрут, 10 одинаковых swipe для pan и отдельный запуск replay. Это короткий сравнительный прогон на одном устройстве, без статистической гарантии для всех устройств.

| Сценарий | Кадры | App Deadline Missed | Среднее / максимум FrameTimeline, мс |
| --- | --- | --- | --- |
| Pan, исходный Blur только после остановки | 379 | 0 | 8.58 / 16.29 |
| Pan, обновляемый Blur | 330 | 0 | 9.87 / 17.53 |
| Replay, исходная версия | 623 | 2 | 10.18 / 49.47 |
| Replay, обновляемый Blur | 624 | 1 | 10.58 / 43.11 |

Во всех трассах `stats` не содержит ошибок/потерь данных и `android_lmk_events` пуст. Replay также содержит Buffer Stuffing (606 → 605 событий), Dropped Frame (15 → 17) и один SurfaceFlinger Scheduling/App Resynced Jitter в новой версии. Это не нулевая общая частота событий jank: таблица отдельно считает именно `App Deadline Missed`. По одной паре трасс эти колебания нельзя приписать изменению Blur. Вызов `MapPanelBlur.request` на main thread в новом pan занимал максимум 1.09 мс; в replay — в среднем 0.486 мс, максимум 0.908 мс, не более 4 вызовов в секундном интервале. Эти времена относятся к самому вызову SDK, а не полному ожиданию callback и масштабированию.

Трассы остаются локально в `build/perfetto/map-{pan,replay}-{baseline,live}.perfetto-trace`. Основной запрос (схема проверена через `LIMIT 0`):

```sql
SELECT COUNT(*) AS frames,
       SUM(CASE WHEN jank_type GLOB '*App Deadline Missed*' THEN 1 ELSE 0 END) AS app_deadline_missed,
       AVG(dur) / 1e6 AS mean_ms,
       MAX(dur) / 1e6 AS max_ms
FROM actual_frame_timeline_slice
WHERE upid IN (SELECT upid FROM process WHERE name = 'com.yavin.parcelonmap');
```

Первоначальные проверки: сборки debug/release всех модулей, 25 unit tests, Lint debug/release и сборка APK инструментальных тестов прошли успешно (`build/map-blur-verification.log`).

При исправлении непрозрачности debug/release и Lint повторно прошли (`build/map-blur-build-lint.log`). Временная диагностика на подключённом SM-S918B с API 37 подтвердила hardware acceleration и получение snapshot размером 477×1024. Причиной визуальной непрозрачности была заливка поверх снимка, а не отсутствие поддержки Android. Диагностическое логирование удалено. Исправленная debug-версия установлена с сохранением данных; вручную проверены экран маршрута и нижняя панель редактора в тёмной теме. На устройствах без поддержки поведение fallback не менялось.

Историческое падение `AppSettingsRepositoryTest.corrupted preferences recover and allow saving a new theme` было вызвано заменой файла через Android `FileStorage` в JVM на Windows. Теперь тест использует реальный `OkioStorage` и дополнительно проверяет несколько записей и чтение сохранённого файла. Код хранилища Android-приложения не менялся; подробности — в [отчёте исправления](datastore-windows-tests.md). Также ранее перезапущен старый Gradle daemon, ссылавшийся на удалённый JBR прежней IDE; новый daemon использует JDK 21 из toolchain.

Исходные обновления Compose и миграция Kotlin/DSL отправлены в origin/master commit `e556669`. Изменения Blur и превью отправлены в commit `7928d83`; исправление теста DataStore — в `f99191a`.

Документация: [Compose Blur](https://developer.android.com/develop/ui/compose/graphics/blur/overview), [Maps Compose MapEffect](https://googlemaps.github.io/android-maps-compose/maps-compose/com.google.maps.android.compose/-map-effect.html).

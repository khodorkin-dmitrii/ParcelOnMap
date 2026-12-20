# Perfetto queries

`analyze_traces.py` проверяет таблицы и PRAGMA table_info перед запросами.
Фактически выполненные SQL и результаты CSV сохраняются в `<run>/trace-analysis/`.
Окно — единственный завершённый `BlurLab.measurement` slice.
FrameTimeline группируется по process/surface/jank classification, без суммирования
разных surfaces в один FPS. Эти rows не выдаются за дедуплицированные presentation events.
Пустая/неподдерживаемая схема означает unavailable, а не ноль.

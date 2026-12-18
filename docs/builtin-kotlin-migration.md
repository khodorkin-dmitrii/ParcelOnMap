# Встроенный Kotlin и новый AGP DSL

## Изменения

- Удалены `android.builtInKotlin=false` и `android.newDsl=false`: AGP 9.3.3 включает обе возможности по умолчанию.
- `org.jetbrains.kotlin.android` удалён из всех трёх модулей, корневого build.gradle.kts и Version Catalog.
- `org.jetbrains.kotlin.kapt` заменён на официальный `com.android.legacy-kapt` 9.3.3 в `:app` и `:data`. Генерация Hilt и Room остаётся на kapt; новый механизм обработки аннотаций в рамках этой миграции не вводился. Этот плагин совместим со встроенным Kotlin и новым DSL, несмотря на слово legacy в названии.
- Hilt runtime/compiler/Gradle plugin обновлены одной версией с 2.57.2 до 2.59.2. Поддержка AGP 9 появилась в 2.59, а 2.59.2 исправляет работу transforms и incremental builds. Выбран patch этой ветки, без перехода на более новые minor-релизы.
- Kotlin 2.4.21 сохранён: существующие Compose Compiler и Serialization plugins в корневом plugins-блоке выравнивают KGP на эту версию. Дополнительный `buildscript` или применение `kotlin-android` для закрепления версии не нужны.
- Room 2.8.4, classpath `kotlin-metadata-jvm` для kapt, JVM target 11, Compose 1.13.1, BOM 2026.12.00, Material 3 1.5.0, AGP 9.3.3 и Gradle 9.5.0 сохранены.
- Исходники приложения, схема Room и DI graph не менялись. `minSdk = 24`, `targetSdk = 36`, `compileSdk = 37.1` сохранены.

## Готовность к Blur

Никакого повышения minSdk или targetSdk для подключения новых Compose Blur API не требуется: проект уже использует подходящие Compose и compileSdk.

- Uniform blur работает на Android 12 / API 31+.
- Progressive Blur (`BlurRadiusSpec`, `Modifier.blur { ... }`) работает на Android 13 / API 33+. На более старых версиях контент отображается без размытия; clipping и alpha продолжают применяться.
- `DialogProperties.backgroundBlurRadius` и `blurBehindRadius` работают на Android 12 / API 31+, но cross-window blur может отсутствовать на конкретном GPU либо отключаться системой, например в режиме энергосбережения. При внедрении нужен читаемый fallback с обычной заливкой/scrim.
- `Modifier.blur` размывает собственное содержимое composable, а не фон за ним. Для стеклянной панели над Google Maps в `ParcelMapScreen.kt` или `RouteBuilderScreen.kt` нельзя просто поставить blur на Card/Surface и ожидать размытой карты. В диалоге названия точки `RouteBuilderScreen.kt` сначала стоит рассмотреть window blur; для панели в том же окне потребуется отдельно выбрать способ backdrop capture с учётом MapView.

Blur пока не внедрён, UI и поведение экранов сохранены. Эти runtime-ограничения нельзя устранить повышением targetSdk.

## Проверки

```powershell
.\gradlew.bat --gradle-user-home .gradle assembleDebug assembleRelease test lint lintRelease :app:assembleDebugAndroidTest --warning-mode all --console plain
.\gradlew.bat --gradle-user-home .gradle buildEnvironment --console plain
```

- Полная проверка завершилась `BUILD SUCCESSFUL`: 339 задач выполнены, без использования up-to-date результатов прежней конфигурации.
- Собраны debug/release APK приложения, AAR обоих library-модулей и debug APK инструментальных тестов. Release APK остаётся unsigned, как и до миграции.
- 25 unit tests пройдены: app — 20, ui — 3, data — 2; падений, ошибок и пропусков нет. Выполнен весь зарегистрированный набор через задачу `test`; дополнительные release unit-test задачи не создавались.
- Lint debug/release успешен: ошибок нет. В app остаются 40 warnings на вариант, ui — 3, data — 0. Предупреждения об отключённом built-in Kotlin, legacy DSL, старом kotlin-android и legacy variant API отсутствуют. Существующие deprecations `Window.statusBarColor` и `navigationBarColor`, рекомендации обновить независимые библиотеки и прежние UI/resource warnings не подавлялись.
- Сгенерированы `ParcelDatabase_Impl` и Hilt SingletonComponent для debug и release. Это проверяет совместимость генерации Room/Hilt и компиляцию DI graph, но не заменяет runtime-тестирование БД.
- `buildEnvironment` подтверждает Kotlin Gradle Plugin 2.4.21, Hilt Gradle Plugin 2.59.2 и legacy-kapt 9.3.3. Добавлять `kotlin-android` обратно для удержания Kotlin 2.4.21 не требуется.
- Визуальные и device instrumentation tests не запускались. Проверено отсутствие изменений minSdk/targetSdk и исходников приложения. Commit и push не выполнялись.

Логи сохранены в игнорируемом `build/builtin-kotlin-verification.log` и `build/builtin-kotlin-environment.log`. XML/HTML test и lint reports находятся в `app/build/reports`, `ui/build/reports` и `data/build/reports`.

Изменены `gradle.properties`, `gradle/libs.versions.toml`, корневой `build.gradle.kts` и build.gradle.kts модулей app/data/ui; добавлен этот отчёт и ссылка на него в отчёте обновления Compose. Gradle Wrapper в этой миграции не менялся — его изменение в общем git diff относится к предыдущему этапу обновления Compose.

## Источники

- [Официальная миграция на встроенный Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin).
- [Новый DSL AGP 9](https://developer.android.com/build/releases/agp-9-0-0-release-notes).
- [Поддержка AGP 9 в Hilt 2.59](https://github.com/google/dagger/releases/tag/dagger-2.59), [исправления 2.59.2](https://github.com/google/dagger/releases/tag/dagger-2.59.2).
- [Blurring in Compose](https://developer.android.com/develop/ui/compose/graphics/blur/overview), [DialogProperties](https://developer.android.com/reference/kotlin/androidx/compose/ui/window/DialogProperties).

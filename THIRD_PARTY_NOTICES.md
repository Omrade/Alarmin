# Сторонние материалы Alarmin 1.0.0

## Основа и условия распространения

Основа проекта — исходный код Alarmius 3.47 (4176) Андрея (Sikambr) и доработки Classic 4184 и Expressive 4183. Автор разрешил независимый форк, публикацию его материалов и выбор редакции GPL. Для Alarmin выбрана [GPL-3.0-or-later](LICENSE). Авторство и дата изменений указаны в [NOTICE](NOTICE) и [AUTHORS.md](AUTHORS.md). Отдельные сторонние материалы сохраняют свои условия.

При распространении изменённых исходников сохраняйте уведомления об авторстве, условиях и отсутствии гарантий, приложите текст лицензии, укажите изменения и дату. При распространении объектного кода учитывайте требования к предоставлению соответствующего исходного кода, включая необходимые сценарии сборки. См. [GPLv3, разделы 1, 4–6 и 14](https://spdx.org/licenses/GPL-3.0-or-later.html).

## Исходники и графика по Apache License 2.0

[Текст Apache License 2.0](DOCS/Apache-2.0.txt) · [Условия распространения, раздел 4](https://www.apache.org/licenses/LICENSE-2.0) · [Совместимость с GPLv3](https://www.apache.org/licenses/GPL-compatibility.html)

Пути даны от [SOURCE/app/src/main](SOURCE/app/src/main).

| Правообладатель | Файлы и изменения |
| --- | --- |
| The Android Open Source Project, 2006 | В `java/com/omrade/alarmin/Misc.java` адаптирован метод `generateViewId` из [View.java](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/view/View.java#30850). |
| The Android Open Source Project, 2007 | `res/anim/shake.xml` и `res/anim/shake_cycle_7.xml`. Заголовки сохранены. |
| The Android Open Source Project, 2008 | `java/com/example/android/apis/os/MorseCodeConverter.java`. Заголовок сохранён. |
| The Android Open Source Project, 2013 | `java/com/example/android/common/view/SlidingTabLayout.java` и `SlidingTabStrip.java`. Изменены интеграция с AndroidX, отображение и поведение вкладок. Изменения отмечены в файлах. |
| Google, [Material Symbols Rounded](https://developers.google.com/fonts/docs/material_symbols) | Векторные ресурсы `res/drawable/ex_symbol_*.xml` с именами `add`, `alarm`, `back`, `backup`, `dark`, `done`, `event`, `info`, `more`, `play`, `repeat`, `settings`, `sound`, `task`. Пиктограммы представлены в формате Android VectorDrawable. |

Шрифт `res/font/widget_second_hand.ttf` содержит созданные проектом глифы секундной стрелки. Для его пересоздания предназначен [Make-Widget-Hand.py](SCRIPTS/Make-Widget-Hand.py) с `fonttools==4.59.1`. Для сборки приложения Python и FontTools не требуются. В таблице OS/2 у шрифта оставлен флаг fsType 0x0004 для встраивания в документы при просмотре и печати. Передавайте генератор вместе с файлом шрифта. Лицензия на вклад разработчика определяется условиями проекта. Мелодии в репозиторий не включены.

## Зависимости и инструменты

При обычной сборке пакеты загружаются из репозиториев Gradle и Maven. [Версии плагинов](SOURCE/build.gradle) и [настройки модуля](SOURCE/app/build.gradle) зафиксированы в проекте. Android Gradle Plugin 9.4.1 и плагин Kotlin Compose 2.5.0 распространяются по Apache-2.0. То же условие указано в POM перечисленных библиотек, для `listenablefuture:1.0` оно унаследовано от `guava-parent:26.0-android`.

| Семейство | Версии, установленные для 1.0.0 Stable |
|---|---|
| Jetpack Compose | BOM 2026.12.00. Animation, Foundation, Runtime, UI и Material Ripple 1.13.1. Material 3 и Material 3 Ripple 1.5.0 |
| Classic и общие представления | ViewPager 1.1.0, CustomView и CustomView PoolingContainer 1.0.0, Core и Core KTX 1.19.0, Core ViewTree 1.0.0, Interpolator 1.0.0 |
| AndroidX Activity и состояние экранов | Activity с Compose и KTX 1.13.0, Lifecycle 2.11.1, SavedState 1.5.0, NavigationEvent 1.1.2, Window 1.5.0 |
| AndroidX Graphics и текст | Graphics Path 1.1.0, Graphics Shapes 1.0.1, Emoji2 1.7.0, Autofill 1.0.0 |
| Вспомогательные AndroidX | Annotation 1.10.0, Annotation Experimental 1.5.1, Arch Core 2.2.0, Collection 1.6.0, Concurrent Futures 1.1.0, ProfileInstaller 1.4.0, Startup Runtime 1.1.1, Tracing 1.2.0, VersionedParcelable 1.1.1 |
| Kotlin и kotlinx | Kotlin Standard Library 2.5.0, Coroutines Core и Android 1.11.0, Serialization Core 1.7.3 |
| Прочие зависимости | JetBrains Annotations 23.0.0, Guava ListenableFuture 1.0, JSpecify 1.0.0 |

[Полный перечень зависимостей](DOCS/dependencies/DEPENDENCIES.md) включает происхождение, доступные исходники и проверку нативной библиотеки. Таблица группирует варианты модулей. Для выпуска сверены 102 записи зависимостей и все 66 доступных SHA-256 артефактов (52 AAR и 14 JAR). Нативные библиотеки для четырёх ABI входят в AndroidX Graphics Path 1.1.0. Дополнительных файлов NOTICE в проверенных архивах библиотек не обнаружено.

[Gradle Wrapper](SOURCE/gradle/wrapper) 9.6.0 и скрипты запуска распространяются по Apache-2.0. Сохранены заголовки скриптов и `META-INF/LICENSE` в JAR. [Контрольные суммы Gradle](https://gradle.org/release-checksums/) для проверки загрузки и запуска приведены ниже.

| Файл | SHA-256 |
| --- | --- |
| `gradle-wrapper.jar` | `497c8c2a7e5031f6aa847f88104aa80a93532ec32ee17bdb8d1d2f67a194a9c7` |
| `gradle-9.6.0-bin.zip` | `bbaeb2fef8710818cf0e261201dab964c572f92b942812df0c3620d62a529a01` |

## Растровые ресурсы

[Пофайловый перечень и SHA-256](DOCS/PNG-140.csv) охватывает 35 имён в четырёх плотностях. Все 140 файлов совпадают с исходными ресурсами Alarmius 3.47 (4176). В отношении 136 файлов основанием служит проверенное разрешение автора на использование, изменение и распространение ресурсов проекта в составе самостоятельного форка. Отдельных художников по метаданным этих файлов установить нельзя.

В каталогах `res/drawable-mdpi`, `res/drawable-hdpi`, `res/drawable-xhdpi` и `res/drawable-xxhdpi` файл `action_permissions.png` соответствует `ic_action_secure.png` из Holo Dark, 10_device_access_secure. Источник — Google, [Android Design Icons 20130926](https://developer.android.com/downloads/design/Android_Design_Icons_20130926.zip), [страница набора в Android Open Source Project](https://android.googlesource.com/platform/frameworks/base/+/7789f4dbeecc23fc0a39e7cd897cef39c6bb984f/docs/html/design/downloads/index.jd). SHA-256 исходного набора `e537d6887f8f9f765042a780c07de2b80ce635e527fc143c798840e251e4473c`.

Эти четыре варианта входят в исходники для разработки и сборки Alarmin и используются в приложении. [Условия Google из NOTICE.txt](DOCS/Android-Design-Icons-NOTICE.txt) разрешают такое использование без ограничений. Они сохраняются за значком. Отдельная лицензия GPL на оригинальный набор пиктограмм и права на товарные знаки Google не заявляются.

Для вкладов в редакции Classic 4184 и Expressive 4183 происхождение описано в [истории проекта](DOCS/ORIGIN.md). Стандартные строки, системные метки и форматы даты перенесены в составе ресурсов оригинального приложения. Дополнительные материалы локализации в поставку не входят.

# Происхождение кода и изменения

[Андрей (Sikambr)](https://github.com/Sikambr) разработал Alarmius 3.47 (4176). [Område](https://github.com/Omrade) ведёт независимый форк Alarmin. Импорт 4176 сделан разработчиком форка из комплекта исходников автора. В нём не было исходного репозитория Git. В первой ревизии совпали 253 пути и 251 файл из 253. В `Setup.java` и `consts.xml` удалены контактная и рекламная информация. Первоначальный автор сохраняет права на свой вклад.

В работе использованы также проектные наработки Classic 4184 для событий и системных команд, Expressive 4183 для Compose, предварительного оповещения и ритма вибрации. Это отдельные доработки линии Alarmius, вошедшие в Alarmin при интеграции. Историю интеграции нельзя считать доказательством авторства каждого заимствованного файла. Сторонние авторы и лицензии перечислены в [уведомлениях](../THIRD_PARTY_NOTICES.md).

## Что изменил разработчик форка

- Отделил пакет, провайдер и действия Android. Перенёс проект на AndroidX, Gradle, Java 17 и Kotlin с Compose. У обеих оболочек общее хранилище SQLite и один механизм доставки.
- Объединил редактирование будильников, задач и событий в двух интерфейсах. Добавил переключение оболочек, выбор способов ввода времени, поиск настроек и отдельную конфигурацию навигации.
- Реализовал секундомер с историей, таймер, мировые часы и настраиваемые виджеты. Доработал восстановление напоминаний, повторы, откладывание и миграции данных.
- В `26814a1` изменил только начальный выбор разделов и оболочки, исправил переключение ярлыка на Android 17, обновил проверки и описание. Код версии остался 6.

## Происхождение снимка

Срез `26814a15052e386dd7cf05f91f47a9a736ccef08` подготовлен 28 декабря 2026 года. История подготовлена отдельно для распространения. Сохранены даты, авторство интеграции и последовательность разработки. Служебные файлы и устаревшие сторонние фрагменты исключены. Изменения документации и испытаний, для которых нельзя перенести исходные записи целиком, отражены в таблице. Для сборки используйте последнюю ревизию. Ниже сохранены даты, идентификаторы и темы всех записей исходного Git. У всех 46 коммитов один интегратор Område (учётная запись Omrade). Идентификаторы относятся к исходному локальному репозиторию. Имена в [AUTHORS.md](../AUTHORS.md) указывают авторство независимо от авторов коммитов.

Относительно Stable в модуле приложения изменены только комментарии в пяти файлах Java и четырнадцати XML. Удалены частные примеры путей и неиспользуемые комментарии. Публичная атрибуция сохранена, уточнены адаптации AOSP и Material Symbols. Добавлены переносимые сценарии, Gradle Wrapper с проверкой SHA-256, лицензии и инструкции. Код и данные приложения в полной копии сохранены. См. [исходные растровые ресурсы и контрольные суммы](PNG-140.csv).

| Дата | Исходный коммит | Изменение |
|---|---|---|
| 2026-12-27 | `acab7f3229ce5917324629c14f2d3f110790a84f` | Import Sikambr Alarmius 3.47 (4176) sources without local files, ad ID or contact address |
| 2026-12-27 | `a3e4584933117b096fd1bdf8cb446980e88b5e33` | Isolate Alarmin namespace, provider authority and action names |
| 2026-12-27 | `85745e1f3642f8396a7295e1cc73501045cc09e3` | Declare GPL-3.0-or-later and build a single AndroidX app with Java 17 and Compose |
| 2026-12-27 | `2b3fed3cb706f7d3eab25b172faad873da40eb39` | Migrate SQLite snapshots to schema 35 and share events, tasks and document storage |
| 2026-12-27 | `ddc3b34f63f3b6c6b9dcd23adf887eeb1dcff687` | Unify delivery, activation rules, ringing, exact snooze and guarded Android commands |
| 2026-12-27 | `ef6bfeca0ab61db40fb1514c153029fc75cbec97` | Connect Classic and Expressive to shared options, launcher aliases, editors, cards and ringing window |
| 2026-12-27 | `7b4f108f9f392c8d92cc65834bb533c0629d407d` | Expose table interfaces to the ringing service across Android runtime packages |
| 2026-12-27 | `14301c6259c1e9365271dceba7923d8b3f4fa93c` | Preserve exact snooze, effect timing and volume between both editors |
| 2026-12-27 | `563e749f25036308902cc26e92b5014c424c9552` | Test separate launcher modes, database recovery, signal delivery and system commands on physical phones |
| 2026-12-27 | `c30345a94fdafee0015375c8f83e10bd4ad1aa33` | Reuse a matching stamped one-shot when SET_ALARM is delivered twice |
| 2026-12-27 | `63f2c043fb059a14b1e8fca9cddebd5cbfbbc730` | Align locks, skip, rescheduling, next occurrence selection and rhythm validation across shells |
| 2026-12-27 | `8ade2a3791301c0ab98503a08f672c9093820402` | Save Expressive drafts as templates and remove disconnected Classic status toggles |
| 2026-12-27 | `9ef71c4d8d1a0449aa1cf795eb8b3a0ca2ff9136` | Use one countdown formatter and fit four-digit snooze intervals in Classic |
| 2026-12-27 | `42cd5b452d81f6938f148afc332ff03f27dd9153` | Remove the Expressive alarm heading, move template editing to the app bar and preview the draft beside sound and vibration |
| 2026-12-27 | `ddf707860218ac3959b3aee0f94e4f9bbfce20a8` | Keep the Expressive add button clear of switches and label it for accessibility in both orientations |
| 2026-12-27 | `4b9abbba02ced78bcceab192415dc5a6aa726c06` | Exercise app bar navigation, draft playback, rotations, live controls and boot recovery on phones |
| 2026-12-27 | `c8d5c91abe380523260fe182355aa320b8ee9efc` | Observe a scheduled silent alarm with the QA process detached |
| 2026-12-27 | `e00cab1288a7a81126303a661a125fac793edf00` | Separate fork and original developer profiles on both About screens |
| 2026-12-27 | `c0a291fe4702c917b6f20ee7a25f6fa77844647d` | Wake older displays at ring time and preserve unedited voice defaults |
| 2026-12-27 | `f2be33322f9b2f4d1298207e450a2bd1d8200dbc` | Share event rows across both shells and guard calendar links, leap dates and reminder state |
| 2026-12-27 | `1c7762e7e7dc7f4ab9ce86918be3137a16344f53` | Keep task status, templates and pending reminders consistent across Classic and Expressive |
| 2026-12-27 | `60e3aa437638685957e610f3e84825973cc558e4` | Exercise both section editors, profiles, calendar ownership and delivery of overdue reminders on Android |
| 2026-12-27 | `c8fb3052d7c9058c19ee069131a05819c23636d3` | Document Classic and Expressive workflows and real acceptance results for both phones |
| 2026-12-27 | `8e3698674de35b914820e55799ffeb76fc392959` | Share settings modes, unify Expressive add actions and fix Classic dial input for alpha.2 |
| 2026-12-27 | `1aefddd89e909a2d1152fd64bed21b9a13da2c98` | Exercise upgrade, two-way settings navigation, all three add actions, dial motion and second ringing |
| 2026-12-27 | `03db41f4ef4934416dd3ed30cb8afb51ebc2c662` | Document alpha.2 settings, migration, dial input and acceptance on both phones |
| 2026-12-27 | `edcb6ec77ffe77e41c85d526e23c96cfad4c857c` | Add interactive alarm clock styles, contextual navigation and shell-aware notifications for alpha.3 |
| 2026-12-27 | `4233e0fda6917637e76d2489bb630386c1e30e78` | Use an Alarmin monogram where SystemUI shows the package alongside notification artwork |
| 2026-12-27 | `44b9bf6bb17a0f8fdf42db3be957ca67659971c6` | Center alarm dials, preserve keyboard input across styles and remove duplicate notification artwork |
| 2026-12-27 | `e1d267a57f665e39f6e2e9d0a016a3ff0220959e` | Exercise dial transitions, keyboard entry, in-place upgrades and notification artwork on physical phones |
| 2026-12-28 | `e4230d46124dfb2d11ae8056612fea74e513e178` | Check the original upcoming reminder across observed Android reboots in the QA harness |
| 2026-12-28 | `0d3c72a0fc8d50694b7f5ca6131685683e88b527` | Document alpha.3 controls, upgrade checks and results on Sony and Lenovo |
| 2026-12-28 | `a3f135dc3e7e8638496b6906748e884791d35643` | Center Classic time inputs, float Expressive add buttons and carry hours on minute drags |
| 2026-12-28 | `741dd7e83fa67366819654a9228ae4535998af75` | Exercise hour carry through delivery, touch jitter, wheel centering and list clearance on hardware |
| 2026-12-28 | `54c312fb7f1bf671610b34198c071af1ca94aade` | Document minute gestures and physical acceptance on Sony and Lenovo |
| 2026-12-28 | `0d960c8c198af8e8e8f7549cd7cae80b5529fbd6` | Build Alarmin alpha.4 with six direct tabs, clock tools and widgets, adaptive dials and task recovery |
| 2026-12-28 | `7368357aeccebdd4f09cffd64f3c8f901775ed78` | Save section order, visibility and stable selection per shell with drag handles and accessible moves |
| 2026-12-28 | `d45574b9630112e117132e6382b96e82486a4a01` | Exercise migrations, reminders, navigation gestures, process recovery and live clock widgets on physical phones |
| 2026-12-28 | `30940a7e79b68c974a983bc062af02d0e68c1327` | Let each clock widget show seconds using launcher clocks and edit placed instances in either shell |
| 2026-12-28 | `ba77732a4fd4c58517932984162a555573783007` | Test live hands, paired drums and per-instance settings across physical host restarts |
| 2026-12-28 | `25512051cf80215329a252ccbc10d11539880bc7` | Document alpha.4 settings, time tools, migrations and device acceptance by APK |
| 2026-12-28 | `0b82af1d8c10d5b1d10db5a474ac42c1d3f8211f` | Integrate stopwatch history, configurable keys, per-widget opacity, editor actions and settings search in alpha.5 |
| 2026-12-28 | `4246a6e83f8389f01506dcd10b90bcbc14c4a8b7` | Exercise alpha.5 settings, history, volume keys, editors and widget updates on physical devices |
| 2026-12-28 | `8d567bfbb0908a70583135f2578f70ad4592226a` | Document alpha.5 features, build commands and device checks by APK |
| 2026-12-28 | `dada2590c3e08a2424a64dd1c1c0547b8b37b7a6` | Release Alarmin 1.0.0 Stable (6) from accepted Alpha5 |
| 2026-12-28 | `26814a15052e386dd7cf05f91f47a9a736ccef08` | Start fresh Alarmin 1.0.0 installs in Expressive with tasks and events visible |

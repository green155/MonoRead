# InkReader

Читалка для Android с двумя режимами экрана:

- **Монохром (e-ink)** для Onyx Boox Palma и других e-ink устройств. Без анимаций и ripple, чистый чёрно-белый, листание кнопками громкости, полный refresh раз в N страниц.
- **Цвет (телефон)**: Material You, анимация перелистывания, свайпы.

Режим выбирается автоматически по производителю устройства и переключается в настройках.

## Статус (v0.6, в работе)
- [x] Два режима экрана, e-ink контроллер (Onyx через SDK по рефлексии + запасной вариант с чёрной вспышкой)
- [x] Зоны тапа (лево/центр/право), кнопки громкости, меню со слайдером страниц, оглавление
- [x] Размер шрифта и поля для «текучих» форматов, отдельно для e-ink и телефона; позиция сохраняется при смене шрифта
- [x] Форматы (см. таблицу ниже)
- [x] DjVu (DjVuLibre через NDK, своя JNI-обёртка)
- [x] Темы страницы: авто, день, ночь, сепия; обложки, автор и прогресс в библиотеке
- [x] Поиск по книге, закладки, выделение текста долгим нажатием, подсветка и заметки
- [x] Перевод выделенного в карточке прямо в читалке (с вариантами из словаря), язык в настройках; запасной вариант — Google Переводчик
- [x] Сноски: нажатие на номер показывает текст сноски, «Перейти» и «Вернуться»
- [x] Два раздела: «Недавние» (8 последних) и «Библиотека» (все книги, поиск, сортировка)
- [x] Добавление сразу многих файлов и целых папок (новые файлы подхватываются), фоновое чтение названий, авторов и обложек
- [x] Убрать книгу из недавних или из библиотеки (долгое нажатие)

## Форматы
| Формат | Чем открывается |
|---|---|
| PDF, XPS/OXPS | MuPDF |
| EPUB, FB2, MOBI/PRC/AZW/AZW3 (без DRM) | MuPDF |
| FB2.ZIP / FBZ | распаковка → MuPDF |
| DOCX, XLSX, PPTX | MuPDF |
| ODT | свой конвертер ODT → HTML → MuPDF (картинки из архива) |
| RTF | свой конвертер RTF → HTML (кодировки `\ansicpg`, `\uN`) → MuPDF |
| TXT, HTML, Markdown, SVG | MuPDF |
| CBZ / CBT | MuPDF |
| CBR (RAR4), CB7, ZIP с картинками | junrar / commons-compress → свой просмотрщик картинок |
| DjVu | DjVuLibre (C++, собирается через NDK из `app/src/main/cpp`) |
| PNG, JPG, TIFF / WEBP, GIF, BMP, HEIC | MuPDF / Android BitmapFactory |

Формат определяется по расширению и по сигнатуре файла (переименованный PDF или ZIP с FB2 тоже откроются).

План и архитектура: [docs/02-architecture.md](docs/02-architecture.md), обзор рынка: [docs/01-readers-research.md](docs/01-readers-research.md).

## Сборка
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`. Нужны JDK 17+, Android SDK (platform 36), NDK 28.2 и CMake 3.31 (ставятся через sdkmanager).

## Тесты
```bash
./gradlew testDebugUnitTest          # конвертеры RTF/ODT, определение форматов
```
Проверка всех форматов на устройстве или эмуляторе (книги генерирует `tools/make_sample_books.py`, нужны `pymupdf` и `py7zr`; DjVu делается утилитами `djvulibre-bin`):
```bash
python3 tools/make_sample_books.py books
adb push books /data/local/tmp/
./gradlew installDebug installDebugAndroidTest
adb shell am instrument -w -e books "$(ls books | paste -sd,)" com.inkreader.test/androidx.test.runner.AndroidJUnitRunner
```

## Лицензия
AGPL-3.0 (из-за MuPDF).

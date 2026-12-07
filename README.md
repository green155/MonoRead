# InkReader

Читалка для Android с двумя режимами экрана:

- **Монохром (e-ink)** для Onyx Boox Palma и других e-ink устройств. Без анимаций и ripple, чистый чёрно-белый, листание кнопками громкости, полный refresh раз в N страниц.
- **Цвет (телефон)**: Material You, анимация перелистывания, свайпы.

Режим выбирается автоматически по производителю устройства и переключается в настройках.

## Статус (v0.1, в работе)
- [x] Два режима экрана, e-ink контроллер (Onyx через SDK по рефлексии + запасной вариант с чёрной вспышкой)
- [x] Открытие PDF (временно через встроенный `PdfRenderer`), недавние книги, позиция чтения
- [x] Зоны тапа (лево/центр/право), кнопки громкости, меню со слайдером страниц
- [ ] MuPDF (EPUB, FB2, MOBI, CBZ, XPS) и DjVuLibre
- [ ] Room-библиотека, сканер папок, обложки

План и архитектура: [docs/02-architecture.md](docs/02-architecture.md), обзор рынка: [docs/01-readers-research.md](docs/01-readers-research.md).

## Сборка
```bash
./gradlew assembleDebug
```
APK: `app/build/outputs/apk/debug/app-debug.apk`. Нужны JDK 17+ и Android SDK (platform 36).

## Лицензия
AGPL-3.0 (из-за MuPDF).

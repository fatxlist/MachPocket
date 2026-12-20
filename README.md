![MachPocket — ARM64 Mach-O on Android](docs/cover.svg)

[![APK](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml/badge.svg)](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml)
![Android 10+](https://img.shields.io/badge/Android-10%2B-75efca)
![ARM64](https://img.shields.io/badge/ABI-arm64--v8a-233449)
[![MIT](https://img.shields.io/badge/license-MIT-ffba76)](LICENSE)

**MachPocket 0.3** runs small iOS ARM64 executables directly on Android. It includes a
limited Objective-C bridge, four example programs and an isolated worker. No iOS image,
Apple SDK, root or Shizuku is required. **Ordinary App Store apps are unsupported.**

**[Скачать APK 0.3](https://raw.githubusercontent.com/fatxlist/MachPocket/2b017cefc5fc3bed697dfe0e119129778cafd5cc/v0.3.0/MachPocket-0.3-arm64.apk)** · [Релиз и SHA-256](https://github.com/fatxlist/MachPocket/releases/tag/v0.3.0) · [Пример Pulse](example/Pulse.m) · [Пример Orbit](example/Orbit.c) · [Как собрать](#сборка)

## Что нового в 0.3

Графические программы открываются в отдельном полноэкранном окне. Поддерживаются файлы Info.plist в XML и двоичном формате, выбор ARM64 из Fat Mach-O и одна простая библиотека в Frameworks. Импортированные программы можно хранить в локальной библиотеке.

## Первый запуск

1. Скачайте APK по ссылке выше. Он подписан тем же ключом, что и первая локальная версия 0.1.
2. Установите APK на Android 10 или новее с ARM64. Все четыре примера уже встроены в приложение.
3. Откройте **Pulse**. Нажмите «Ещё один» дважды. Сердце сменится звездой, затем молнией. Счётчик покажет 002. «Сбросить» возвращает сердце и 000.
4. Закройте окно и запустите **Orbit**. Программа построит фрактал Мандельброта. Введите 4 в поле аргумента и повторите запуск для увеличения.

5. Запустите **Hello World**. Это [исходник Майка Донаги](https://github.com/leachim6/hello-world/blob/a152253b102999bf31988fef077101022e2ad1a5/o/Objective%20C.m) без изменений, собранный для ARM64 iOS с минимальным заголовком Foundation. Ожидается строка `Hello World` и код 0. [Лицензия MIT](example/hello/LICENSE).
6. Скачайте [Linked.ipa](https://raw.githubusercontent.com/fatxlist/MachPocket/2b017cefc5fc3bed697dfe0e119129778cafd5cc/v0.3.0/Linked.ipa), нажмите **Выбрать IPA или Mach-O** и **Сохранить**. Откройте Linked из библиотеки. В Info.plist указано имя Compute. Эта программа вызывает функцию из Scale.dylib и возвращает `main → 42`. Крестик рядом с названием удаляет только сохранённую копию.

> [!IMPORTANT]
> CI создаёт новый отладочный ключ при каждой сборке. Android разрешает обновление поверх старого APK только при совпадении сертификатов. Для регулярных локальных обновлений сохраните свой файл ключа вне Git.

## Что запускается

| Возможность | Поддержка в 0.2 |
| --- | --- |
| Исполняемый файл | ARM64 Mach-O PIE для iOS с LC_MAIN, тонкий или Fat32/Fat64, до 32 МиБ до выбора среза |
| IPA | До 128 МиБ, один пакет .app. Имя программы из CFBundleExecutable, при отсутствии — имя папки без .app |
| Консоль | `puts`, `strlen`, `strcmp`, один аргумент, до 16 КиБ вывода |
| Objective-C | Отдельные вызовы objc_msgSend, создание класса и регистрация обработчика через class_addMethod |
| Foundation | Строки UTF-8, ASCII-литералы, NSLog без подстановок, короткие массивы, словарь с одной парой |
| Интерфейс | Часть UIApplicationMain, UIWindow и UIViewController. Вертикальный список из подписей, кнопок и изображений. Три встроенных символа и отдельные PNG/JPEG из корня пакета |
| Библиотека | Один файл @rpath/*.dylib из Frameworks до 4 МиБ с независимыми функциями в __text, без дополнительных зависимостей |
| Не поддерживается | Swift, ARC, произвольные классы из метаданных, полноценные UIKit и Foundation, Metal, Darwin syscalls, arm64e, сториборды, Assets.car, зашифрованные IPA |

Проверка перед запуском читает заголовок и зависимости. Успешная проверка не гарантирует, что все символы и методы реализованы. Ориентируйтесь на исходники примеров при подготовке собственных программ.

## Как это работает

- [PackageFile](src/PackageFile.java) читает файл без распаковки путей на диск. [Compatibility](src/Compatibility.java) проверяет архитектуру, шифрование, точку входа и зависимости.
- [Session](src/Session.java) передаёт образ через общую память в [отдельный процесс](src/Worker.java). На один вызов отводится четыре секунды.
- [Загрузчик](runner.c) размещает сегменты в памяти, обрабатывает часть chained fixups и вызывает main. Базовый адрес образа — 0x100000000, выравнивание сегментов — 16 КиБ, предел образа — 64 МиБ.
- [Мост Objective-C](bridge.h) переводит поддерживаемые сообщения в описание окна. Android рисует элементы и возвращает индекс кнопки. Обработчик внутри Mach-O меняет состояние, затем Android обновляет окно. Объекты живут до закрытия сеанса.

> [!WARNING]
> Запускайте только доверенные сборки. MachPocket выполняет машинный код без проверки подписи. Изоляция процесса не гарантирует безопасность вредоносных файлов. Приложение не запрашивает сеть и доступ ко всему хранилищу.

## Сборка

Linux x64, JDK 21, Android SDK Platform 37.0, Build Tools 37.0.0, NDK r29, Clang и ld64.lld 18 или 19, Python 3 и zip. Задайте ANDROID_HOME и ANDROID_NDK_HOME.

```bash
CLANG=clang-18 LD64=ld64.lld-18 bash build.sh
```

Результаты находятся в `build/MachPocket.apk` и `build/assets/`. Локальный ключ создаётся в `build/debug.jks`. Не добавляйте его в репозиторий. Для среды без NDK предусмотрен режим CROSS_GCC для GNU ARM64 с совместимыми импортами libc.

[GitHub Actions](.github/workflows/apk.yml) собирает APK, проверяет подпись и запускает тесты Java и ARM64 под QEMU. Тесты проверяют импорт пакетов, выбор среза, вывод Orbit и Hello World, привязку Scale.dylib и реакции Pulse на три нажатия. Они не заменяют проверку Android-интерфейса на устройстве.

## Обратная связь

После попытки запуска нажмите **Сохранить отчёт**. В файл попадут модель телефона, версия API, сведения о проверке и результат программы. Проверьте текст перед отправкой.

В [Issues](https://github.com/fatxlist/MachPocket/issues) укажите модель телефона, версию Android, номер сборки, действие и текст ошибки. Не публикуйте приватные приложения и личные данные.

[MIT](LICENSE) · Независимый экспериментальный проект.

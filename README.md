![MachPocket — ARM64 Mach-O on Android](docs/cover.svg)

[![APK](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml/badge.svg)](https://github.com/fatxlist/MachPocket/actions/workflows/apk.yml)
![Android 10+](https://img.shields.io/badge/Android-10%2B-75efca)
![ARM64](https://img.shields.io/badge/ABI-arm64--v8a-233449)
[![MIT](https://img.shields.io/badge/license-MIT-ffba76)](LICENSE)

**MachPocket 0.2** runs small iOS ARM64 executables directly on Android. It includes a
limited Objective-C bridge, two example programs and an isolated worker. No iOS image,
Apple SDK, root or Shizuku is required. **Ordinary App Store apps are unsupported.**

**[Скачать APK 0.2](https://raw.githubusercontent.com/fatxlist/MachPocket/818df469be8ab5eaa8221c031e21bbbb77f4b3f3/v0.2.0/MachPocket-0.2-arm64.apk)** · [Релиз и SHA-256](https://github.com/fatxlist/MachPocket/releases/tag/v0.2.0) · [Пример Pulse](example/Pulse.m) · [Пример Orbit](example/Orbit.c) · [Как собрать](#сборка)

## Первый запуск

1. Скачайте APK по ссылке выше. Он подписан тем же ключом, что и первая локальная версия 0.1.
2. Установите APK на Android 10 или новее с ARM64. Оба примера уже встроены в приложение.
3. Откройте **Pulse**. Нажмите «Ещё один» дважды. Сердце сменится звездой, затем молнией. Счётчик покажет 002. «Сбросить» возвращает сердце и 000.
4. Закройте окно и запустите **Orbit**. Программа построит фрактал Мандельброта. Введите 4 в поле аргумента и повторите запуск для увеличения.

> [!IMPORTANT]
> CI создаёт новый отладочный ключ при каждой сборке. Android разрешает обновление поверх старого APK только при совпадении сертификатов. Для регулярных локальных обновлений сохраните свой файл ключа вне Git.

## Что запускается

| Возможность | Поддержка в 0.2 |
| --- | --- |
| Исполняемый файл | Один ARM64 Mach-O PIE для iOS с LC_MAIN, до 8 МиБ |
| IPA | Файл с совпадающим именем в `Payload/Name.app/Name` |
| Консоль | `puts`, `strlen`, `strcmp`, один аргумент, до 16 КиБ вывода |
| Objective-C | Отдельные вызовы objc_msgSend, создание класса и регистрация обработчика через class_addMethod |
| Foundation | Строки UTF-8, короткие массивы, словарь с одной парой |
| Интерфейс | Одно окно, подписи, кнопки и три встроенных изображения. Элементы размещаются вертикально |
| Не поддерживается | Swift, ARC, произвольные классы из метаданных, полноценные UIKit и Foundation, Metal, Darwin syscalls, arm64e, Fat Mach-O, зашифрованные IPA |

Проверка перед запуском читает заголовок и зависимости. Успешная проверка не гарантирует, что все символы и методы реализованы. Ориентируйтесь на исходники примеров при подготовке собственных программ.

## Как это работает

- [PackageFile](src/PackageFile.java) читает файл без распаковки путей на диск. [Compatibility](src/Compatibility.java) проверяет архитектуру, шифрование, точку входа и зависимости.
- [Session](src/Session.java) передаёт образ через общую память в [отдельный процесс](src/Worker.java). На один вызов отводится четыре секунды.
- [Загрузчик](runner.c) размещает сегменты в памяти, обрабатывает часть chained fixups и вызывает main. Базовый адрес образа — 0x100000000, выравнивание сегментов — 16 КиБ, предел образа — 16 МиБ.
- [Мост Objective-C](bridge.h) переводит поддерживаемые сообщения в описание окна. Android рисует элементы и возвращает индекс кнопки. Обработчик внутри Mach-O меняет состояние, затем Android обновляет окно. Объекты живут до закрытия сеанса.

> [!WARNING]
> Запускайте только доверенные сборки. MachPocket выполняет машинный код без проверки подписи. Изоляция процесса не гарантирует безопасность вредоносных файлов. Приложение не запрашивает сеть и доступ ко всему хранилищу.

## Сборка

Linux x64, JDK 21, Android SDK Platform 37.0, Build Tools 37.0.0, NDK r29, Clang и ld64.lld 18 или 19, Python 3 и zip. Задайте ANDROID_HOME и ANDROID_NDK_HOME.

```bash
CLANG=clang-18 LD64=ld64.lld-18 bash build.sh
```

Результаты находятся в `build/MachPocket.apk` и `build/assets/`. Локальный ключ создаётся в `build/debug.jks`. Не добавляйте его в репозиторий. Для среды без NDK предусмотрен режим CROSS_GCC для GNU ARM64 с совместимыми импортами libc.

[GitHub Actions](.github/workflows/apk.yml) собирает APK, проверяет подпись и запускает тесты Java и ARM64 под QEMU. Тесты сверяют вывод Orbit и реакции Pulse на три нажатия. Они не заменяют проверку Android-интерфейса на устройстве.

## Обратная связь

В [Issues](https://github.com/fatxlist/MachPocket/issues) укажите модель телефона, версию Android, номер сборки, действие и текст ошибки. Не публикуйте приватные приложения и личные данные.

[MIT](LICENSE) · Независимый экспериментальный проект.

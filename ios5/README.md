# Senko Flower для iOS 5–7

Порт гостевого API Звука на Objective-C и небольшой плеер на UIKit. Введите название песни или имя артиста, выберите трек, чтобы запустить превью, и нажмите «Стоп», чтобы остановить его. Превью воспроизводит системный AVPlayer.

Минимальная версия — iOS 5.0, архитектура — ARMv7. Приложение использует гостевую сессию. Вход, библиотека аккаунта и полные треки из настольной версии пока не перенесены.

## Сборка

Нужны SDK эпохи iOS 6–7 с ARMv7 (проверен SDK 6.1), Clang, Apple-совместимый линкер с ARMv7 и Python 3 для упаковки. В WSL/Linux задайте путь к линкеру. На macOS можно запустить скрипт из окружения соответствующего Xcode и дать ему определить пути через `xcrun`.

```sh
cd ios5
IOS_SDK=/path/to/iPhoneOS6.1.sdk APPLE_LD=/path/to/ld64 sh build.sh
```

Результаты — `build/Payload/SenkoFlower.app` и `build/SenkoFlower-unsigned.ipa`. Для установки на устройство приложению нужна подпись, которую принимает это устройство.

Приложение обращается по HTTPS к `id.zvuk.com`, `zvuk.com` и CDN, который Звук указывает для превью. Используется системная проверка сертификатов. Совместимость этих соединений зависит от версии прошивки и её хранилища сертификатов, её нужно проверить на целевых устройствах.

На iOS 5.1.1 в LightTouch поиск получил HTTP 418 и код отчёта Звука. При воспроизведении с Windows запрос гостевой сессии прошёл, а поиск получил ту же HTML-страницу «Ошибка доступа». На том же компьютере исходный Python SDK получил результаты поиска и MP3-превью.

Для диагностики соберите IPA с `DIAGNOSTICS=1`. Пакет появится в `build/diagnostics/SenkoFlower-unsigned.ipa`. При HTTP-ошибке приложение покажет этап запроса, статус, хост ответа и код отчёта, если сервер его прислал. Те же данные можно найти в системном логе iOS по метке `[SenkoNetwork]`.

## Локальная проверка User-Agent

В каталоге `ios5/` выполните `UA_PROBE_HOST=192.168.1.10 sh build.sh`, подставив локальный IPv4-адрес компьютера с LightTouch. На этом компьютере запустите `py -3 ios5/ua_echo.py 192.168.1.10` из корня репозитория с тем же адресом. Сервер принимает локальный HTTP POST на порту `18765` и по умолчанию работает 30 минут.

Установите `build/ua-probe/SenkoFlower-unsigned.ipa` как отдельное приложение. В LightTouch включите Direct и доступ к локальной сети. На экране User-Agent нажмите «Проверить User-Agent». Приложение покажет заголовок, который получил локальный сервер. Сборка содержит только этот тест и использует системный `NSURLConnection`.

## Подключение API к другому приложению

Добавьте `ZVLegacyClient.h` и `ZVLegacyClient.m` в проект и включите ARC для клиента. Скопируйте общий [файл запросов Senko Flower](../src/main/resources/zvuk-operations.json) в ресурсы приложения под именем `operations.json`. Методы клиента вызывают блоки завершения на главной очереди.

```objc
NSURL *operations = [[NSBundle mainBundle] URLForResource:@"operations" withExtension:@"json"];
NSError *error = nil;
ZVLegacyClient *client = [[ZVLegacyClient alloc] initWithOperationsURL:operations error:&error];
if (!client) {
    NSLog(@"%@", error.localizedDescription);
    return;
}
[client searchTracks:@"Кино" limit:5 completion:^(NSDictionary *result, NSError *searchError) {
    if (searchError) {
        NSLog(@"%@", searchError.localizedDescription);
        return;
    }
    NSDictionary *track = [[result objectForKey:@"tracks"] firstObject];
    NSLog(@"%@", [track objectForKey:@"title"]);
}];
```

`previewForTrack:completion:` возвращает HTTPS-ссылку на превью по идентификатору трека. `executeQuery:variables:completion:` позволяет вызывать именованные GraphQL-запросы из общего JSON в рамках гостевой сессии.

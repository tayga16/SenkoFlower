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

При проверке с Windows запрос поиска с User-Agent старого CFNetwork получил HTTP 418 («Ошибка доступа»). На том же компьютере исходный Python SDK получил результаты поиска и MP3-превью. Прямой доступ из iOS к сервису пока не подтверждён.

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

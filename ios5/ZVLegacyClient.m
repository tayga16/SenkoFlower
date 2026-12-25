#import "ZVLegacyClient.h"
#import <dispatch/dispatch.h>

static NSString *const ZVErrorDomain = @"ZVLegacyClient";
static NSString *const ZVGraphQL = @"https://zvuk.com/api/v1/graphql";
static NSString *const ZVRefresh = @"https://id.zvuk.com/web-api/v2/token/refresh";

static NSError *ZVError(NSInteger code, NSString *message) {
    return [NSError errorWithDomain:ZVErrorDomain
                               code:code
                           userInfo:@{NSLocalizedDescriptionKey: message}];
}

static NSDictionary *ZVObject(id value) {
    return [value isKindOfClass:[NSDictionary class]] ? value : nil;
}

static NSArray *ZVArray(id value) {
    return [value isKindOfClass:[NSArray class]] ? value : nil;
}

static NSString *ZVUUID(void) {
    CFUUIDRef uuid = CFUUIDCreate(kCFAllocatorDefault);
    NSString *value = CFBridgingRelease(CFUUIDCreateString(kCFAllocatorDefault, uuid));
    CFRelease(uuid);
    return [value lowercaseString];
}

#if ZV_NETWORK_DIAGNOSTICS
static NSString *ZVResponseID(NSHTTPURLResponse *response, NSData *data) {
    if ([response statusCode] == 418 && [[response MIMEType] isEqualToString:@"text/html"] &&
        [data length] > 0) {
        NSData *prefix = [data subdataWithRange:NSMakeRange(0, MIN([data length], 65536))];
        // The report ID uses ASCII. Latin-1 also tolerates a truncated UTF-8 body.
        NSString *html = [[NSString alloc] initWithData:prefix encoding:NSISOLatin1StringEncoding];
        NSRegularExpression *pattern = [NSRegularExpression
            regularExpressionWithPattern:@"\\bID:[ \\t]*([A-Za-z0-9_-]{4,80})(?=[ \\t\\r\\n<]|$)"
            options:0 error:NULL];
        NSTextCheckingResult *match = [pattern firstMatchInString:html options:0
                                                            range:NSMakeRange(0, [html length])];
        if (match) return [html substringWithRange:[match rangeAtIndex:1]];
    }
    NSDictionary *headers = [response allHeaderFields];
    NSCharacterSet *invalid = [[NSCharacterSet characterSetWithCharactersInString:
        @"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-"] invertedSet];
    for (NSString *key in headers) {
        NSString *name = [key lowercaseString];
        if (![name isEqualToString:@"x-request-id"] &&
            ![name isEqualToString:@"x-correlation-id"] &&
            ![name isEqualToString:@"cf-ray"]) continue;
        id value = [headers objectForKey:key];
        if ([value isKindOfClass:[NSString class]] && [value length] > 0 && [value length] <= 80 &&
            [value rangeOfCharacterFromSet:invalid].location == NSNotFound) return value;
    }
    return nil;
}
#endif

@implementation ZVLegacyClient {
    NSDictionary *_operations;
    NSString *_deviceID;
    NSString *_instanceID;
    dispatch_queue_t _queue;
    BOOL _sessionReady;
}

- (id)initWithOperationsURL:(NSURL *)operationsURL error:(NSError **)error {
    self = [super init];
    if (!self) return nil;

    NSData *data = operationsURL ? [NSData dataWithContentsOfURL:operationsURL options:0 error:error] : nil;
    if (!data) {
        if (!operationsURL && error) *error = ZVError(1, @"В приложении отсутствует operations.json.");
        return nil;
    }
    id payload = [NSJSONSerialization JSONObjectWithData:data options:0 error:error];
    if (!payload) return nil;
    NSMutableDictionary *operations = [NSMutableDictionary dictionary];
    for (id row in ZVArray([ZVObject(payload) objectForKey:@"operations"])) {
        NSDictionary *item = ZVObject(row);
        id name = [item objectForKey:@"name"];
        id document = [item objectForKey:@"document"];
        if ([[item objectForKey:@"operation"] isEqual:@"query"] &&
            [name isKindOfClass:[NSString class]] && [document isKindOfClass:[NSString class]]) {
            [operations setObject:document forKey:name];
        }
    }
    if (!operations.count) {
        if (error) *error = ZVError(2, @"В operations.json нет запросов GraphQL.");
        return nil;
    }
    _operations = [operations copy];
    NSUserDefaults *defaults = [NSUserDefaults standardUserDefaults];
    @synchronized ([ZVLegacyClient class]) {
        _deviceID = [defaults stringForKey:@"ZVLegacyDeviceID"];
        if (!_deviceID.length) {
            _deviceID = ZVUUID();
            [defaults setObject:_deviceID forKey:@"ZVLegacyDeviceID"];
        }
    }
    _instanceID = ZVUUID();
    _queue = dispatch_queue_create("io.github.tayga16.zvuk", DISPATCH_QUEUE_SERIAL);
    return self;
}

- (void)dealloc {
#if !OS_OBJECT_USE_OBJC
    if (_queue) dispatch_release(_queue);
#endif
}

- (NSData *)post:(NSData *)body to:(NSString *)address graphQL:(BOOL)graphQL error:(NSError **)error {
    NSMutableURLRequest *request =
        [NSMutableURLRequest requestWithURL:[NSURL URLWithString:address]
                                cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
                            timeoutInterval:25];
    [request setHTTPMethod:@"POST"];
    [request setHTTPBody:body];
    [request setValue:@"https://zvuk.com" forHTTPHeaderField:@"Origin"];
    [request setValue:@"https://zvuk.com/" forHTTPHeaderField:@"Referer"];
    [request setValue:@"ru-RU,ru;q=0.9,en;q=0.7" forHTTPHeaderField:@"Accept-Language"];
    [request setValue:_deviceID forHTTPHeaderField:@"X-Device-Id"];
    [request setValue:_instanceID forHTTPHeaderField:@"X-App-Instance"];
    if (graphQL) {
        [request setValue:@"application/json" forHTTPHeaderField:@"Content-Type"];
        [request setValue:@"application/graphql-response+json" forHTTPHeaderField:@"Accept"];
        [request setValue:ZVUUID() forHTTPHeaderField:@"X-Request-Id"];
    } else {
        [request setValue:@"application/json" forHTTPHeaderField:@"Accept"];
    }

#if ZV_NETWORK_DIAGNOSTICS
    NSArray *cookies = [[NSHTTPCookieStorage sharedHTTPCookieStorage] cookiesForURL:[request URL]];
    NSCharacterSet *invalidCookieName = [[NSCharacterSet characterSetWithCharactersInString:
        @"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-"] invertedSet];
    NSMutableOrderedSet *cookieNames = [NSMutableOrderedSet orderedSet];
    for (NSHTTPCookie *cookie in cookies) {
        NSString *name = [cookie name];
        if ([name length] > 0 && [name length] <= 40 &&
            [name rangeOfCharacterFromSet:invalidCookieName].location == NSNotFound) {
            [cookieNames addObject:name];
        }
    }
    NSString *cookieSummary = [[cookieNames array] componentsJoinedByString:@", "];
#endif
    NSURLResponse *response = nil;
    NSData *data = [NSURLConnection sendSynchronousRequest:request returningResponse:&response error:error];
#if ZV_NETWORK_DIAGNOSTICS
    NSString *responseID = nil;
    if ([response isKindOfClass:[NSHTTPURLResponse class]]) {
        NSHTTPURLResponse *http = (NSHTTPURLResponse *)response;
        responseID = ZVResponseID(http, data);
        NSLog(@"[SenkoNetwork] %@ => host=%@ HTTP=%ld response_id=%@ stored_cookies=%lu eligible_names=%@ mime=%@",
              address, [[http URL] host], (long)[http statusCode], responseID ?: @"-",
              (unsigned long)[cookies count], cookieSummary.length ? cookieSummary : @"-", [http MIMEType] ?: @"-");
    } else if (*error) {
        NSLog(@"[SenkoNetwork] %@ => %@ %ld", address, (*error).domain, (long)(*error).code);
    }
#endif
    if (!data) return nil;
    if (![response isKindOfClass:[NSHTTPURLResponse class]]) {
        *error = ZVError(3, @"Звук вернул неожиданный ответ.");
        return nil;
    }
    NSInteger status = [(NSHTTPURLResponse *)response statusCode];
    if (status < 200 || status >= 300) {
#if ZV_NETWORK_DIAGNOSTICS
        NSString *phase = graphQL ? @"Запрос к каталогу" : @"Гостевая сессия";
        NSString *message = [NSString stringWithFormat:@"%@ · HTTP %ld (%@)",
                             phase, (long)status, [[response URL] host]];
        if (responseID) {
            message = [message stringByAppendingFormat:@"\nКод отчёта %@", responseID];
        }
        message = [message stringByAppendingFormat:@"\nCookies для URL: %lu · %@\n%@",
                   (unsigned long)[cookies count], [response MIMEType] ?: @"-",
                   cookieSummary.length ? cookieSummary : @"—"];
#else
        NSString *message = status == 418 ? @"Звук отклонил запрос клиента (HTTP 418)." :
            [NSString stringWithFormat:@"Звук вернул HTTP %ld.", (long)status];
#endif
        *error = ZVError(status, message);
        return nil;
    }
    if ([[[response MIMEType] lowercaseString] isEqualToString:@"text/html"]) {
        NSString *phase = graphQL ? @"Запрос к каталогу" : @"Гостевая сессия";
        *error = ZVError(3, [NSString stringWithFormat:@"%@ · HTTP %ld · вместо ответа API пришла HTML-страница.",
                            phase, (long)status]);
        return nil;
    }
    return data;
}

- (BOOL)refreshSession:(NSError **)error {
    _sessionReady = NO;
    if (![self post:[NSData data] to:ZVRefresh graphQL:NO error:error]) return NO;
    _sessionReady = YES;
    return YES;
}

- (NSDictionary *)decodeGraphQLResponse:(NSData *)data error:(NSError **)error {
    id json = [NSJSONSerialization JSONObjectWithData:data options:0 error:error];
    if (!json) return nil;
    NSDictionary *response = ZVObject(json);
    id errors = [response objectForKey:@"errors"];
    NSArray *rows = ZVArray(errors);
    if (errors && errors != [NSNull null] && !rows) {
        *error = ZVError(6, @"Некорректный список ошибок GraphQL.");
        return nil;
    }
    if (rows.count) {
        NSMutableArray *messages = [NSMutableArray arrayWithCapacity:rows.count];
        for (id row in rows) {
            NSDictionary *entry = ZVObject(row);
            if (!entry) {
                *error = ZVError(6, @"Некорректный список ошибок GraphQL.");
                return nil;
            }
            id message = [entry objectForKey:@"message"];
            [messages addObject:[message isKindOfClass:[NSString class]] && [message length]
                ? message : @"Ошибка GraphQL."];
        }
        *error = ZVError(6, [messages componentsJoinedByString:@"\n"]);
        return nil;
    }
    NSDictionary *result = ZVObject([response objectForKey:@"data"]);
    if (!result) *error = ZVError(3, @"Звук вернул неожиданный ответ.");
    return result;
}

- (NSDictionary *)execute:(NSString *)name variables:(NSDictionary *)variables error:(NSError **)error {
    NSString *query = name ? [_operations objectForKey:name] : nil;
    if (!query) {
        *error = ZVError(4, @"Запрос GraphQL отсутствует в operations.json.");
        return nil;
    }
    NSDictionary *payload = @{@"operationName": name, @"query": query, @"variables": variables ?: @{}};
    if (![NSJSONSerialization isValidJSONObject:payload]) {
        *error = ZVError(5, @"Переменные GraphQL должны быть совместимы с JSON.");
        return nil;
    }
    NSData *body = [NSJSONSerialization dataWithJSONObject:payload options:0 error:error];
    if (!body) return nil;

    for (NSUInteger attempt = 0; attempt < 2; attempt++) {
        if (!_sessionReady && ![self refreshSession:error]) return nil;
        NSData *data = [self post:body to:ZVGraphQL graphQL:YES error:error];
        if (data) return [self decodeGraphQLResponse:data error:error];
        if (![(*error).domain isEqualToString:ZVErrorDomain] || (*error).code != 401) return nil;
        _sessionReady = NO;
        if (attempt == 0) *error = nil;
    }
    return nil;
}

- (void)executeQuery:(NSString *)name variables:(NSDictionary *)variables completion:(ZVResult)completion {
    dispatch_async(_queue, ^{
        @autoreleasepool {
            NSError *error = nil;
            NSDictionary *result = [self execute:name variables:variables error:&error];
            dispatch_async(dispatch_get_main_queue(), ^{ completion(result, error); });
        }
    });
}

- (void)searchTracks:(NSString *)query limit:(NSUInteger)limit completion:(ZVResult)completion {
    NSString *text = [query stringByTrimmingCharactersInSet:[NSCharacterSet whitespaceAndNewlineCharacterSet]];
    if (!text.length) {
        dispatch_async(dispatch_get_main_queue(), ^{ completion(@{@"tracks": @[]}, nil); });
        return;
    }
    NSDictionary *variables = @{
        @"query": text, @"limit": @(MIN(MAX(limit, 1), 50)), @"tracks": @YES,
        @"artists": @NO, @"releases": @NO, @"playlists": @NO, @"books": @NO,
        @"bookAuthors": @NO, @"episodes": @NO, @"podcasts": @NO
    };
    [self executeQuery:@"getSearchAll" variables:variables completion:^(NSDictionary *result, NSError *error) {
        if (error) {
            completion(nil, error);
            return;
        }
        NSDictionary *search = ZVObject([result objectForKey:@"search"]);
        NSDictionary *tracks = ZVObject([search objectForKey:@"tracks"]);
        completion(@{@"tracks": ZVArray([tracks objectForKey:@"items"]) ?: @[]}, nil);
    }];
}

- (void)previewForTrack:(NSString *)trackID completion:(ZVPreviewResult)completion {
    if (!trackID.length) {
        dispatch_async(dispatch_get_main_queue(), ^{ completion(nil, ZVError(7, @"У трека нет идентификатора.")); });
        return;
    }
    NSDictionary *variables = @{@"ids": @[trackID], @"quality": @"sq", @"encodeType": @"fp", @"useHLSv2": @YES};
    [self executeQuery:@"getStream" variables:variables completion:^(NSDictionary *result, NSError *error) {
        if (error) {
            completion(nil, error);
            return;
        }
        NSArray *media = ZVArray([result objectForKey:@"mediaContents"]);
        NSDictionary *item = media.count ? ZVObject([media objectAtIndex:0]) : nil;
        id preview = [ZVObject([item objectForKey:@"stream"]) objectForKey:@"preview"];
        NSURL *url = [preview isKindOfClass:[NSString class]] ? [NSURL URLWithString:preview] : nil;
        if (![[[url scheme] lowercaseString] isEqualToString:@"https"] || ![url host].length) {
            completion(nil, ZVError(8, @"Звук не предоставил HTTPS-ссылку на превью."));
            return;
        }
        completion(url, nil);
    }];
}

@end

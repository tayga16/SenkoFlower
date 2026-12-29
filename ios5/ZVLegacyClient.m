#import "ZVLegacyClient.h"
#import <Security/Security.h>
#import <dispatch/dispatch.h>

static NSString *const ZVErrorDomain = @"ZVLegacyClient";
static NSString *const ZVGraphQL = @"https://zvuk.com/api/v1/graphql";
static NSString *const ZVRefresh = @"https://id.zvuk.com/web-api/v2/token/refresh";
static NSString *const ZVProfile = @"https://zvuk.com/api/tiny/profile";
static NSString *const ZVUserAgent =
    @"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) "
    @"Chrome/159.0.0.0 Safari/537.36 Edg/159.0.0.0";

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

static NSURL *ZVStreamURL(id value) {
    NSURL *url = [value isKindOfClass:[NSString class]] ? [NSURL URLWithString:value] : nil;
    return [[[url scheme] lowercaseString] isEqualToString:@"https"] && [url host].length ? url : nil;
}

static NSString *ZVUUID(void) {
    CFUUIDRef uuid = CFUUIDCreate(kCFAllocatorDefault);
    NSString *value = CFBridgingRelease(CFUUIDCreateString(kCFAllocatorDefault, uuid));
    CFRelease(uuid);
    return [value lowercaseString];
}

static NSDictionary *ZVTokenItem(void) {
    return @{(__bridge id)kSecClass: (__bridge id)kSecClassGenericPassword,
             (__bridge id)kSecAttrService: [[NSBundle mainBundle] bundleIdentifier],
             (__bridge id)kSecAttrAccount: @"zvuk-browser-token"};
}

static NSString *ZVReadToken(void) {
    NSMutableDictionary *query = [ZVTokenItem() mutableCopy];
    [query setObject:@YES forKey:(__bridge id)kSecReturnData];
    CFTypeRef value = NULL;
    if (SecItemCopyMatching((__bridge CFDictionaryRef)query, &value) != errSecSuccess) return nil;
    NSData *data = CFBridgingRelease(value);
    return [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
}

static OSStatus ZVSaveToken(NSString *token) {
    NSDictionary *query = ZVTokenItem();
    NSDictionary *values = @{(__bridge id)kSecValueData: [token dataUsingEncoding:NSUTF8StringEncoding],
                             (__bridge id)kSecAttrAccessible: (__bridge id)kSecAttrAccessibleWhenUnlockedThisDeviceOnly};
    OSStatus status = SecItemUpdate((__bridge CFDictionaryRef)query, (__bridge CFDictionaryRef)values);
    if (status != errSecItemNotFound) return status;
    NSMutableDictionary *item = [query mutableCopy];
    [item addEntriesFromDictionary:values];
    return SecItemAdd((__bridge CFDictionaryRef)item, NULL);
}

// Keep the credential scoped to the HTTPS origin, including when CFNetwork redirects a request.
@interface ZVAccountRequest : NSObject <NSURLConnectionDataDelegate>
@property (nonatomic, strong) NSMutableData *data;
@property (nonatomic, strong) NSURLResponse *response;
@property (nonatomic, strong) NSError *error;
@property (nonatomic) BOOL finished;
@end

@implementation ZVAccountRequest

- (NSURLRequest *)connection:(NSURLConnection *)connection willSendRequest:(NSURLRequest *)request
            redirectResponse:(NSURLResponse *)redirect {
    if (!redirect) return request;
    NSURL *url = request.URL;
    if (![[url.scheme lowercaseString] isEqualToString:@"https"] ||
        ![[url.host lowercaseString] isEqualToString:@"zvuk.com"] ||
        (url.port && url.port.integerValue != 443) || url.user || url.password ||
        ![request.HTTPMethod isEqualToString:connection.originalRequest.HTTPMethod]) {
        self.error = ZVError(9, @"Звук перенаправил запрос аккаунта на другой адрес.");
        self.finished = YES;
        return nil;
    }
    NSMutableURLRequest *next = [request mutableCopy];
    [next setHTTPShouldHandleCookies:NO];
    for (NSString *header in @[@"X-Auth-Token", @"Cookie"]) {
        [next setValue:[connection.originalRequest valueForHTTPHeaderField:header] forHTTPHeaderField:header];
    }
    return next;
}

- (void)connection:(NSURLConnection *)connection didReceiveResponse:(NSURLResponse *)response {
    self.response = response;
    self.data = [NSMutableData data];
}

- (void)connection:(NSURLConnection *)connection didReceiveData:(NSData *)data {
    [self.data appendData:data];
}

- (void)connection:(NSURLConnection *)connection didFailWithError:(NSError *)error {
    if (!self.finished) self.error = error;
    self.finished = YES;
}

- (void)connectionDidFinishLoading:(NSURLConnection *)connection {
    self.finished = YES;
}

@end

#if ZV_NETWORK_DIAGNOSTICS
static NSString *ZVCookieSummary(NSArray *cookies) {
    NSCharacterSet *invalidName = [[NSCharacterSet characterSetWithCharactersInString:
        @"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789._-"] invertedSet];
    NSMutableArray *entries = [NSMutableArray array];
    for (NSHTTPCookie *cookie in cookies) {
        NSString *name = [cookie name];
        if (!name.length || name.length > 40 ||
            [name rangeOfCharacterFromSet:invalidName].location != NSNotFound) continue;
        // A server can put opaque identifiers in a cookie's Path attribute.
        NSString *path = [cookie path];
        if (![@[@"/", @"/web-api", @"/web-api/v2/token", @"/web-api/v2/token/",
               @"/web-api/v2/token/refresh", @"/api", @"/api/v1", @"/api/v1/graphql"] containsObject:path]) {
            path = @"(other)";
        }
        NSString *domain = [[cookie domain] lowercaseString];
        if (![@[@"zvuk.com", @".zvuk.com", @"id.zvuk.com", @".id.zvuk.com"] containsObject:domain]) {
            domain = @"(other)";
        }
        [entries addObject:[NSString stringWithFormat:@"%@(%@,%@,secure=%d,httpOnly=%d)",
            name, domain, path, [cookie isSecure], [cookie isHTTPOnly]]];
    }
    return entries.count ? [entries componentsJoinedByString:@"; "] : @"-";
}

static BOOL ZVHasResponseHeader(NSHTTPURLResponse *response, NSString *name) {
    for (NSString *key in [response allHeaderFields]) {
        if ([key caseInsensitiveCompare:name] == NSOrderedSame) return YES;
    }
    return NO;
}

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
    NSString *_accountToken;
    BOOL _storedAccountToken;
    BOOL _tokenIsTemporary;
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
    _accountToken = ZVReadToken();
    _storedAccountToken = _accountToken.length > 0;
    _queue = dispatch_queue_create("io.github.tayga16.zvuk", DISPATCH_QUEUE_SERIAL);
    return self;
}

- (void)dealloc {
#if !OS_OBJECT_USE_OBJC
    if (_queue) dispatch_release(_queue);
#endif
}

- (NSData *)send:(NSData *)body to:(NSString *)address token:(NSString *)token error:(NSError **)error {
    BOOL graphQL = [address isEqualToString:ZVGraphQL];
    BOOL profile = [address isEqualToString:ZVProfile];
    NSMutableURLRequest *request =
        [NSMutableURLRequest requestWithURL:[NSURL URLWithString:address]
                                cachePolicy:NSURLRequestReloadIgnoringLocalCacheData
                            timeoutInterval:25];
    [request setHTTPMethod:profile ? @"GET" : @"POST"];
    [request setHTTPBody:body];
    [request setValue:ZVUserAgent forHTTPHeaderField:@"User-Agent"];
    [request setValue:@"https://zvuk.com" forHTTPHeaderField:@"Origin"];
    [request setValue:@"https://zvuk.com/" forHTTPHeaderField:@"Referer"];
    [request setValue:@"ru-RU,ru;q=0.9,en;q=0.7" forHTTPHeaderField:@"Accept-Language"];
    [request setValue:_deviceID forHTTPHeaderField:@"X-Device-Id"];
    [request setValue:_instanceID forHTTPHeaderField:@"X-App-Instance"];
    if (token) {
        [request setHTTPShouldHandleCookies:NO];
        [request setValue:token forHTTPHeaderField:@"X-Auth-Token"];
        [request setValue:[@"AT=" stringByAppendingString:token] forHTTPHeaderField:@"Cookie"];
    }
    if (graphQL) {
        [request setValue:@"application/json" forHTTPHeaderField:@"Content-Type"];
        [request setValue:@"application/graphql-response+json" forHTTPHeaderField:@"Accept"];
        [request setValue:ZVUUID() forHTTPHeaderField:@"X-Request-Id"];
    } else {
        [request setValue:@"application/json" forHTTPHeaderField:@"Accept"];
    }

#if ZV_NETWORK_DIAGNOSTICS
    NSHTTPCookieStorage *storage = [NSHTTPCookieStorage sharedHTTPCookieStorage];
    NSURL *catalogURL = [NSURL URLWithString:ZVGraphQL];
    NSArray *eligible = [storage cookiesForURL:[request URL]];
    NSString *phase = graphQL ? @"Запрос к каталогу" : (profile ? @"Профиль" : @"Гостевая сессия");
    if (!graphQL && !profile) {
        NSLog(@"[SenkoNetwork] refresh catalog_before=%@", ZVCookieSummary([storage cookiesForURL:catalogURL]));
    }
#endif
    NSURLResponse *response = nil;
    NSData *data = nil;
    if (token) {
        ZVAccountRequest *transfer = [[ZVAccountRequest alloc] init];
        NSURLConnection *connection = [[NSURLConnection alloc] initWithRequest:request delegate:transfer startImmediately:NO];
        NSRunLoop *loop = [NSRunLoop currentRunLoop];
        NSString *mode = @"ZVAccountRequest";
        NSDate *deadline = [NSDate dateWithTimeIntervalSinceNow:25];
        [connection scheduleInRunLoop:loop forMode:mode];
        [connection start];
        while (!transfer.finished && [deadline timeIntervalSinceNow] > 0) {
            if (![loop runMode:mode beforeDate:deadline]) break;
        }
        [connection cancel];
        if (!transfer.finished) transfer.error = ZVError(10, @"Истекло время ожидания ответа Звука.");
        response = transfer.response;
        if (transfer.error) *error = transfer.error;
        else data = transfer.data;
    } else {
        data = [NSURLConnection sendSynchronousRequest:request returningResponse:&response error:error];
    }
#if ZV_NETWORK_DIAGNOSTICS
    NSString *responseID = nil;
    if ([response isKindOfClass:[NSHTTPURLResponse class]]) {
        NSHTTPURLResponse *http = (NSHTTPURLResponse *)response;
        NSURL *finalURL = [http URL];
        BOOL hasSetCookie = ZVHasResponseHeader(http, @"Set-Cookie");
        responseID = token ? nil : ZVResponseID(http, data);
        NSLog(@"[SenkoNetwork] %@ %@ %@ => final_scheme=%@ final_host=%@ url_changed=%d HTTP=%ld MIME=%@ response_id=%@ request_bytes=%lu response_bytes=%lu set_cookie=%d location=%d eligible_before=%@",
              graphQL ? @"catalog" : (profile ? @"profile" : @"refresh"), request.HTTPMethod, address, [finalURL scheme], [finalURL host],
              ![finalURL isEqual:[request URL]], (long)[http statusCode], [http MIMEType] ?: @"-",
              responseID ?: @"-", (unsigned long)body.length, (unsigned long)data.length,
              hasSetCookie, ZVHasResponseHeader(http, @"Location"), ZVCookieSummary(eligible));
        if (hasSetCookie && !token) {
            NSArray *parsed = [NSHTTPCookie cookiesWithResponseHeaderFields:[http allHeaderFields] forURL:finalURL];
            NSLog(@"[SenkoNetwork] %@ final_set_cookie_parsed=%@", graphQL ? @"catalog" : @"refresh",
                  ZVCookieSummary(parsed));
        }
    } else if (error && *error) {
        NSLog(@"[SenkoNetwork] %@ %@ => %@ %ld", request.HTTPMethod, address, (*error).domain, (long)(*error).code);
    }
    if (!graphQL && !profile) {
        NSLog(@"[SenkoNetwork] refresh catalog_after=%@ cookie_policy=%lu handles_cookies=%d",
              ZVCookieSummary([storage cookiesForURL:catalogURL]),
              (unsigned long)[storage cookieAcceptPolicy], [request HTTPShouldHandleCookies]);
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
        NSString *message = [NSString stringWithFormat:@"%@ · HTTP %ld (%@)",
                             phase, (long)status, [[response URL] host]];
        if (responseID) {
            message = [message stringByAppendingFormat:@"\nКод отчёта %@", responseID];
        }
        message = [message stringByAppendingFormat:@"\nCookies для URL: %lu · %@",
                   token ? 1UL : (unsigned long)[eligible count], [response MIMEType] ?: @"-"];
#else
        NSString *message = status == 418 ? @"Звук отклонил запрос клиента (HTTP 418)." :
            [NSString stringWithFormat:@"Звук вернул HTTP %ld.", (long)status];
#endif
        *error = ZVError(status, message);
        return nil;
    }
    if ([[[response MIMEType] lowercaseString] isEqualToString:@"text/html"]) {
        NSString *phase = graphQL ? @"Запрос к каталогу" : (profile ? @"Профиль" : @"Гостевая сессия");
        *error = ZVError(3, [NSString stringWithFormat:@"%@ · HTTP %ld · вместо ответа API пришла HTML-страница.",
                            phase, (long)status]);
        return nil;
    }
    return data;
}

- (BOOL)refreshSession:(NSError **)error {
    _sessionReady = NO;
    if (![self send:[NSData data] to:ZVRefresh token:nil error:error]) return NO;
    _sessionReady = YES;
    return YES;
}

- (NSError *)verifyAccountToken:(NSString *)token {
    NSError *error = nil;
    NSData *data = [self send:nil to:ZVProfile token:token error:&error];
    if (!data) {
        if ([error.domain isEqualToString:ZVErrorDomain] && (error.code == 401 || error.code == 403)) {
            return ZVError(error.code, @"Звук отклонил токен. Вставьте действующий токен профиля.");
        }
        return error ?: ZVError(3, @"Звук вернул неожиданный ответ.");
    }
    NSDictionary *response = ZVObject([NSJSONSerialization JSONObjectWithData:data options:0 error:NULL]);
    NSDictionary *profile = ZVObject([response objectForKey:@"result"]);
    if (!profile) return ZVError(3, @"Звук не вернул данные профиля.");
    id anonymous = [profile objectForKey:@"is_anonymous"];
    id registered = [profile objectForKey:@"is_registered"];
    if ([anonymous isEqual:@NO] || ((!anonymous || anonymous == [NSNull null]) && [registered isEqual:@YES])) {
        return nil;
    }
    return ZVError(11, @"Звук не подтвердил вход. Вставьте токен профиля аккаунта.");
}

- (void)completeAccount:(ZVAccountResult)completion error:(NSError *)error {
    BOOL hasToken = _accountToken.length > 0;
    dispatch_async(dispatch_get_main_queue(), ^{ completion(hasToken, error); });
}

- (void)checkAccountWithCompletion:(ZVAccountResult)completion {
    dispatch_async(_queue, ^{
        NSError *error = _accountToken ? [self verifyAccountToken:_accountToken] : nil;
        if (_accountToken && !error && _tokenIsTemporary) {
            error = ZVError(12, @"Токен принят. Связка ключей недоступна, вход действует до перезапуска.");
        }
        [self completeAccount:completion error:error];
    });
}

- (void)importToken:(NSString *)value completion:(ZVAccountResult)completion {
    NSString *token = [[value stringByTrimmingCharactersInSet:[NSCharacterSet whitespaceAndNewlineCharacterSet]]
        stringByTrimmingCharactersInSet:[NSCharacterSet characterSetWithCharactersInString:@"\""]];
    dispatch_async(_queue, ^{
        NSCharacterSet *invalid = [[NSCharacterSet characterSetWithCharactersInString:
            @"abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_.~+/="] invertedSet];
        if (!token.length || [token rangeOfCharacterFromSet:invalid].location != NSNotFound) {
            [self completeAccount:completion error:ZVError(11, @"Вставьте значение поля token из профиля Звука.")];
            return;
        }
        NSError *error = [self verifyAccountToken:token];
        if (!error) {
            OSStatus status = ZVSaveToken(token);
            _accountToken = token;
            _tokenIsTemporary = status != errSecSuccess;
            if (status == errSecSuccess) {
                _storedAccountToken = YES;
            } else {
                error = ZVError(12, @"Токен принят. Не удалось сохранить его в связке ключей. Вход действует до перезапуска.");
            }
        }
        [self completeAccount:completion error:error];
    });
}

- (void)signOutWithCompletion:(ZVAccountResult)completion {
    dispatch_async(_queue, ^{
        OSStatus status = SecItemDelete((__bridge CFDictionaryRef)ZVTokenItem());
        if (_storedAccountToken && status != errSecSuccess && status != errSecItemNotFound) {
            [self completeAccount:completion error:ZVError(12, @"Не удалось удалить токен из связки ключей.")];
            return;
        }
        _accountToken = nil;
        _storedAccountToken = NO;
        _tokenIsTemporary = NO;
        _sessionReady = NO;
        [self completeAccount:completion error:nil];
    });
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

    if (_accountToken) {
        NSData *data = [self send:body to:ZVGraphQL token:_accountToken error:error];
        if (!data && [(*error).domain isEqualToString:ZVErrorDomain] && (*error).code == 401) {
            *error = ZVError(401, @"Звук больше не принимает токен. Замените его в настройках.");
        }
        return data ? [self decodeGraphQLResponse:data error:error] : nil;
    }
    for (NSUInteger attempt = 0; attempt < 2; attempt++) {
        if (!_sessionReady && ![self refreshSession:error]) return nil;
        NSData *data = [self send:body to:ZVGraphQL token:nil error:error];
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

- (void)streamsForTrack:(NSString *)trackID completion:(ZVStreamResult)completion {
    if (!trackID.length) {
        dispatch_async(dispatch_get_main_queue(), ^{ completion(nil, nil, ZVError(7, @"У трека нет идентификатора.")); });
        return;
    }
    dispatch_async(_queue, ^{
        @autoreleasepool {
            BOOL signedIn = _accountToken.length > 0;
            NSDictionary *variables = @{@"ids": @[trackID], @"quality": @"sq", @"encodeType": @"fp",
                                        @"useHLSv2": @(signedIn)};
            NSError *error = nil;
            NSDictionary *result = [self execute:@"getStream" variables:variables error:&error];
            NSArray *media = ZVArray([result objectForKey:@"mediaContents"]);
            NSDictionary *item = media.count ? ZVObject([media objectAtIndex:0]) : nil;
            NSDictionary *stream = ZVObject([item objectForKey:@"stream"]);
            NSURL *preview = ZVStreamURL([stream objectForKey:@"preview"]);
            NSMutableArray *fullStreams = [NSMutableArray array];
            if (signedIn && result) {
                NSDictionary *streamV3 = ZVObject([item objectForKey:@"streamV3"]);
                for (id value in @[[stream objectForKey:@"high"] ?: [NSNull null],
                                   [stream objectForKey:@"mid"] ?: [NSNull null],
                                   [streamV3 objectForKey:@"hls"] ?: [NSNull null]]) {
                    NSURL *url = ZVStreamURL(value);
                    if (url && ![url isEqual:preview] && ![fullStreams containsObject:url]) {
                        [fullStreams addObject:url];
                    }
                }
            }
            if (!error && !preview && !fullStreams.count) {
                error = ZVError(8, @"Звук не предоставил поток для этого трека.");
            }
            NSArray *urls = [fullStreams copy];
            dispatch_async(dispatch_get_main_queue(), ^{ completion(urls, preview, error); });
        }
    });
}

@end

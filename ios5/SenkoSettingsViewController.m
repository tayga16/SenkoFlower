#import "SenkoSettingsViewController.h"
#import "ZVLegacyClient.h"
#include <math.h>

typedef struct {
    CGFloat x, y, z;
} CubePoint;

typedef struct {
    unsigned topLeft, topRight, bottomLeft;
    unsigned column, row;
    CGFloat red, green, blue;
} CubeFace;

static const CubePoint CubeVertices[] = {
    {-1, -1, -1}, {1, -1, -1}, {-1, 1, -1}, {1, 1, -1},
    {-1, -1,  1}, {1, -1,  1}, {-1, 1,  1}, {1, 1,  1},
};

static const CubeFace CubeFaces[] = {
    {0, 1, 4, 1, 0, 0.51, 0.46, 0.24},
    {0, 4, 2, 0, 1, 0.22, 0.43, 0.48},
    {4, 5, 6, 1, 1, 0.21, 0.37, 0.57},
    {5, 1, 7, 2, 1, 0.29, 0.43, 0.31},
    {1, 0, 3, 3, 1, 0.47, 0.32, 0.49},
    {6, 7, 2, 1, 2, 0.57, 0.33, 0.25},
};

@interface SenkoCubeView : UIView
- (void)updateRotation:(NSTimeInterval)elapsed;
@end

@implementation SenkoCubeView {
    UIImage *_textures[6];
    CGFloat _rotationX;
    CGFloat _rotationY;
}

- (id)initWithFrame:(CGRect)frame {
    self = [super initWithFrame:frame];
    if (self) {
        self.backgroundColor = [UIColor clearColor];
        self.opaque = NO;
        self.contentMode = UIViewContentModeRedraw;
        self.isAccessibilityElement = YES;
        self.accessibilityLabel = @"Вращающийся куб";
        __attribute__((objc_precise_lifetime)) UIImage *netImage = [UIImage imageNamed:@"CubeNet.png"];
        CGImageRef net = [netImage CGImage];
        if (net && CGImageGetWidth(net) == 512 && CGImageGetHeight(net) == 512) {
            for (NSUInteger i = 0; i < 6; i++) {
                CubeFace face = CubeFaces[i];
                CGImageRef tile = CGImageCreateWithImageInRect(net, CGRectMake(face.column * 128, face.row * 128, 128, 128));
                if (tile) {
                    _textures[i] = [UIImage imageWithCGImage:tile];
                    CGImageRelease(tile);
                }
            }
        }
        [self updateRotation:0];
    }
    return self;
}

- (void)updateRotation:(NSTimeInterval)elapsed {
    CGFloat angle = elapsed * 0.8;
    _rotationX = fmod(0.43 + angle, 2 * M_PI);
    _rotationY = fmod(0.65 + angle, 2 * M_PI);
    [self setNeedsDisplay];
}

- (void)drawRect:(CGRect)rect {
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGRect bounds = self.bounds;
    const CGFloat scale = MIN(CGRectGetWidth(bounds), CGRectGetHeight(bounds)) * 0.27;
    const CGFloat sinX = sin(_rotationX), cosX = cos(_rotationX);
    const CGFloat sinY = sin(_rotationY), cosY = cos(_rotationY);
    CGPoint projected[8];
    for (NSUInteger i = 0; i < 8; i++) {
        CubePoint vertex = CubeVertices[i];
        CGFloat x = vertex.x * cosY + vertex.z * sinY;
        CGFloat z = vertex.z * cosY - vertex.x * sinY;
        CGFloat y = vertex.y * cosX + z * sinX;
        projected[i] = CGPointMake(CGRectGetMidX(bounds) + x * scale, CGRectGetMidY(bounds) + y * scale);
    }

    CGRect tile = CGRectMake(0, 0, 128, 128);
    for (NSUInteger i = 0; i < 6; i++) {
        CubeFace face = CubeFaces[i];
        CGPoint origin = projected[face.topLeft];
        CGPoint right = projected[face.topRight];
        CGPoint bottom = projected[face.bottomLeft];
        CGFloat ax = right.x - origin.x, ay = right.y - origin.y;
        CGFloat bx = bottom.x - origin.x, by = bottom.y - origin.y;
        if (ax * by - ay * bx <= 0) continue;

        CGContextSaveGState(context);
        CGContextConcatCTM(context, CGAffineTransformMake(ax / 128, ay / 128, bx / 128, by / 128, origin.x, origin.y));
        if (_textures[i]) {
            [_textures[i] drawInRect:tile];
        } else {
            CGContextSetRGBFillColor(context, face.red, face.green, face.blue, 1);
            CGContextFillRect(context, tile);
            CGContextSetRGBStrokeColor(context, 0.82, 0.84, 0.87, 1);
            CGContextSetLineWidth(context, 3);
            CGContextStrokeRect(context, CGRectInset(tile, 2, 2));
        }
        CGContextRestoreGState(context);
    }
}

@end

@interface SenkoSettingsViewController () <UIAlertViewDelegate>
@end

@implementation SenkoSettingsViewController {
    UIScrollView *_scroll;
    UILabel *_author;
    SenkoCubeView *_cube;
    NSTimer *_timer;
    NSTimeInterval _animationStart;
    ZVLegacyClient *_client;
    UILabel *_accountStatus;
    UIButton *_tokenButton;
#if ZV_NETWORK_DIAGNOSTICS
    UIButton *_fileButton;
#endif
    UIButton *_checkButton;
    UIButton *_signOutButton;
    BOOL _accountBusy;
}

- (id)initWithClient:(ZVLegacyClient *)client {
    self = [super initWithNibName:nil bundle:nil];
    if (self) _client = client;
    return self;
}

- (UIButton *)accountButton:(NSString *)title action:(SEL)action {
    UIButton *button = [UIButton buttonWithType:UIButtonTypeRoundedRect];
    [button setTitle:title forState:UIControlStateNormal];
    [button addTarget:self action:action forControlEvents:UIControlEventTouchUpInside];
    [_scroll addSubview:button];
    return button;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = @"Настройки";
    self.view.backgroundColor = [UIColor groupTableViewBackgroundColor];
    _scroll = [[UIScrollView alloc] initWithFrame:CGRectZero];
    [self.view addSubview:_scroll];

    _author = [[UILabel alloc] initWithFrame:CGRectZero];
    _author.text = @"Автор — tayga16";
    _author.font = [UIFont boldSystemFontOfSize:18];
    _author.textColor = [UIColor colorWithRed:0.24 green:0.30 blue:0.39 alpha:1];
    _author.shadowColor = [UIColor whiteColor];
    _author.shadowOffset = CGSizeMake(0, 1);
    _author.backgroundColor = [UIColor clearColor];
    _author.textAlignment = UITextAlignmentCenter;
    [_scroll addSubview:_author];

    _cube = [[SenkoCubeView alloc] initWithFrame:CGRectZero];
    [_scroll addSubview:_cube];

    if (_client) {
        _accountStatus = [[UILabel alloc] initWithFrame:CGRectZero];
        _accountStatus.backgroundColor = [UIColor clearColor];
        _accountStatus.font = [UIFont systemFontOfSize:15];
        _accountStatus.textAlignment = UITextAlignmentCenter;
        _accountStatus.lineBreakMode = UILineBreakModeWordWrap;
        _accountStatus.numberOfLines = 0;
        [_scroll addSubview:_accountStatus];
        _tokenButton = [self accountButton:@"Ввести токен Звука" action:@selector(promptForToken)];
#if ZV_NETWORK_DIAGNOSTICS
        _fileButton = [self accountButton:@"Импортировать из файла" action:@selector(importTokenFile)];
#endif
        _checkButton = [self accountButton:@"Проверить токен" action:@selector(checkAccount)];
        _signOutButton = [self accountButton:@"Выйти из аккаунта" action:@selector(signOut)];
        _checkButton.hidden = YES;
        _signOutButton.hidden = YES;
        [self checkAccount];
    }
}

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    _scroll.frame = self.view.bounds;
    CGFloat width = CGRectGetWidth(_scroll.bounds);
    CGFloat height = CGRectGetHeight(_scroll.bounds);
    CGFloat top = height >= 700 ? 44 : 14;
    _author.frame = CGRectMake(0, top, width, 28);
    top = CGRectGetMaxY(_author.frame) + 6;
    CGFloat statusWidth = MAX(0, MIN(360, width - 32));
    CGFloat statusHeight = 0;
    CGFloat accountHeight = 0;
    NSArray *buttons = nil;
    if (_client) {
        CGSize size = [_accountStatus.text sizeWithFont:_accountStatus.font
                                     constrainedToSize:CGSizeMake(statusWidth, CGFLOAT_MAX)
                                         lineBreakMode:UILineBreakModeWordWrap];
        statusHeight = ceil(size.height);
        buttons = @[_tokenButton,
#if ZV_NETWORK_DIAGNOSTICS
                    _fileButton,
#endif
                    _checkButton, _signOutButton];
        accountHeight = 10 + statusHeight + 10;
        for (UIButton *button in buttons) {
            if (!button.hidden) accountHeight += 50;
        }
    }

    // Fit a single-line account status and all four actions on a 320 x 480 screen.
    // A longer error can scroll without shrinking the buttons or the cube further.
    CGFloat cubeSize = MIN(MIN(width, width >= 600 ? 236 : 188), MAX(120, height - top - accountHeight - 6));
    _cube.frame = CGRectMake(floor((width - cubeSize) / 2), top, cubeSize, cubeSize);
    top = CGRectGetMaxY(_cube.frame);
    if (_client) {
        _accountStatus.frame = CGRectMake(floor((width - statusWidth) / 2), top + 10, statusWidth, statusHeight);
        top = CGRectGetMaxY(_accountStatus.frame) + 10;
        CGFloat buttonWidth = MIN(268, statusWidth);
        for (UIButton *button in buttons) {
            if (button.hidden) continue;
            button.frame = CGRectMake(floor((width - buttonWidth) / 2), top, buttonWidth, 44);
            top = CGRectGetMaxY(button.frame) + 6;
        }
    }
    _scroll.contentSize = CGSizeMake(width, top + 6);
}

- (void)setAccountBusy:(BOOL)busy message:(NSString *)message {
    _accountBusy = busy;
    _accountStatus.text = message;
    _tokenButton.enabled = !busy;
#if ZV_NETWORK_DIAGNOSTICS
    _fileButton.enabled = !busy;
#endif
    _checkButton.enabled = !busy;
    _signOutButton.enabled = !busy;
    [self.view setNeedsLayout];
}

- (void)showAccountState:(BOOL)hasToken error:(NSError *)error {
    [_tokenButton setTitle:hasToken ? @"Заменить токен" : @"Ввести токен Звука" forState:UIControlStateNormal];
    _checkButton.hidden = !hasToken;
    _signOutButton.hidden = !hasToken;
    [self setAccountBusy:NO message:error.localizedDescription ?: (hasToken ? @"Токен принят Звуком" : @"Гостевой режим")];
}

- (void)checkAccount {
    if (_accountBusy) return;
    [self setAccountBusy:YES message:@"Проверяем токен…"];
    [_client checkAccountWithCompletion:^(BOOL hasToken, NSError *error) {
        [self showAccountState:hasToken error:error];
    }];
}

- (void)promptForToken {
    if (_accountBusy) return;
    UIAlertView *alert = [[UIAlertView alloc] initWithTitle:@"Токен Звука"
                                                  message:@"Вставьте значение поля token из профиля Звука."
                                                 delegate:self cancelButtonTitle:@"Отмена" otherButtonTitles:@"Проверить", nil];
    alert.alertViewStyle = UIAlertViewStyleSecureTextInput;
    UITextField *field = [alert textFieldAtIndex:0];
    field.autocorrectionType = UITextAutocorrectionTypeNo;
    field.autocapitalizationType = UITextAutocapitalizationTypeNone;
    [alert show];
}

- (void)alertView:(UIAlertView *)alertView clickedButtonAtIndex:(NSInteger)buttonIndex {
    if (buttonIndex == alertView.cancelButtonIndex || _accountBusy) return;
    UITextField *field = [alertView textFieldAtIndex:0];
    NSString *token = field.text;
    field.text = nil;
    [self verifyToken:token];
}

#if ZV_NETWORK_DIAGNOSTICS
- (void)importTokenFile {
    if (_accountBusy) return;
    NSURL *documents = [[[NSFileManager defaultManager] URLsForDirectory:NSDocumentDirectory
                                                              inDomains:NSUserDomainMask] lastObject];
    NSURL *file = [documents URLByAppendingPathComponent:@"senko-token.txt"];
    NSFileManager *manager = [NSFileManager defaultManager];
    NSDictionary *attributes = [manager attributesOfItemAtPath:file.path error:NULL];
    if (!attributes) {
        [self setAccountBusy:NO message:@"Поместите senko-token.txt в папку Documents приложения."];
        return;
    }
    if (![[attributes objectForKey:NSFileType] isEqualToString:NSFileTypeRegular] || attributes.fileSize > 16384) {
        [self setAccountBusy:NO message:@"Нужен небольшой текстовый файл senko-token.txt."];
        return;
    }
    NSString *token = [NSString stringWithContentsOfURL:file encoding:NSUTF8StringEncoding error:NULL];
    if (![manager removeItemAtURL:file error:NULL]) {
        [self setAccountBusy:NO message:@"Не удалось удалить senko-token.txt из Documents."];
        return;
    }
    if (!token.length) {
        [self setAccountBusy:NO message:@"Файл пуст или сохранён в другой кодировке. Используйте UTF-8."];
        return;
    }
    if ([token characterAtIndex:0] == 0xFEFF) token = [token substringFromIndex:1];
    [self verifyToken:token];
}
#endif

- (void)verifyToken:(NSString *)token {
    [self setAccountBusy:YES message:@"Проверяем токен…"];
    [_client importToken:token completion:^(BOOL hasToken, NSError *error) {
        [self showAccountState:hasToken error:error];
    }];
}

- (void)signOut {
    if (_accountBusy) return;
    [self setAccountBusy:YES message:@"Выходим из аккаунта…"];
    [_client signOutWithCompletion:^(BOOL hasToken, NSError *error) {
        [self showAccountState:hasToken error:error];
    }];
}

- (void)viewDidAppear:(BOOL)animated {
    [super viewDidAppear:animated];
    _animationStart = [[NSProcessInfo processInfo] systemUptime];
    _timer = [NSTimer timerWithTimeInterval:1.0 / 30 target:self
                                  selector:@selector(rotateCube:) userInfo:nil repeats:YES];
    [[NSRunLoop mainRunLoop] addTimer:_timer forMode:NSRunLoopCommonModes];
}

- (void)viewWillDisappear:(BOOL)animated {
    [super viewWillDisappear:animated];
    [_timer invalidate];
    _timer = nil;
}

- (void)rotateCube:(NSTimer *)timer {
    [_cube updateRotation:[[NSProcessInfo processInfo] systemUptime] - _animationStart];
}

@end

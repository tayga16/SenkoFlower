#import <UIKit/UIKit.h>
#import <dispatch/dispatch.h>

@interface UAProbeController : UIViewController
@end

@implementation UAProbeController {
    UILabel *_result;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = @"User-Agent";
    self.view.backgroundColor = [UIColor whiteColor];

    CGFloat width = CGRectGetWidth(self.view.bounds) - 32;
    _result = [[UILabel alloc] initWithFrame:CGRectMake(16, 92, width, 150)];
    _result.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    _result.numberOfLines = 0;
    _result.textAlignment = UITextAlignmentCenter;
    _result.text = [NSString stringWithFormat:@"Локальный сервер\n%@:18765", SENKO_PROBE_HOST];
    [self.view addSubview:_result];

    UIButton *button = [UIButton buttonWithType:UIButtonTypeRoundedRect];
    button.frame = CGRectMake(16, 20, width, 44);
    button.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    [button setTitle:@"Проверить User-Agent" forState:UIControlStateNormal];
    [button addTarget:self action:@selector(checkUserAgent:) forControlEvents:UIControlEventTouchUpInside];
    [self.view addSubview:button];
}

- (void)checkUserAgent:(UIButton *)button {
    button.enabled = NO;
    _result.text = @"Отправляю локальный запрос…";
    dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT, 0), ^{
        NSString *address = [NSString stringWithFormat:@"http://%@:18765/user-agent", SENKO_PROBE_HOST];
        NSMutableURLRequest *request = [NSMutableURLRequest requestWithURL:[NSURL URLWithString:address]
            cachePolicy:NSURLRequestReloadIgnoringLocalCacheData timeoutInterval:8];
        request.HTTPMethod = @"POST";
        request.HTTPBody = [NSData data];
        request.HTTPShouldHandleCookies = NO;

        NSURLResponse *response = nil;
        NSError *error = nil;
        NSData *data = [NSURLConnection sendSynchronousRequest:request returningResponse:&response error:&error];
        NSString *message = error.localizedDescription;
        if ([response isKindOfClass:[NSHTTPURLResponse class]]) {
            NSInteger status = [(NSHTTPURLResponse *)response statusCode];
            if (status == 200) {
                message = [[NSString alloc] initWithData:data encoding:NSUTF8StringEncoding];
            } else {
                message = [NSString stringWithFormat:@"HTTP %ld", (long)status];
            }
        }
        dispatch_async(dispatch_get_main_queue(), ^{
            _result.text = message ?: @"Пустой ответ";
            button.enabled = YES;
        });
    });
}

@end

@interface UAProbeDelegate : UIResponder <UIApplicationDelegate>
@property (nonatomic, strong) UIWindow *window;
@end

@implementation UAProbeDelegate

- (BOOL)application:(UIApplication *)application didFinishLaunchingWithOptions:(NSDictionary *)options {
    self.window = [[UIWindow alloc] initWithFrame:[UIScreen mainScreen].bounds];
    self.window.rootViewController = [[UINavigationController alloc]
        initWithRootViewController:[[UAProbeController alloc] init]];
    [self.window makeKeyAndVisible];
    return YES;
}

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass([UAProbeDelegate class]));
    }
}

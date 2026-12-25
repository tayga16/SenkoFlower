#import <UIKit/UIKit.h>
#import <AVFoundation/AVFoundation.h>
#import "ZVLegacyClient.h"

static NSDictionary *TrackFields(id value) {
    return [value isKindOfClass:[NSDictionary class]] ? value : nil;
}

static NSString *Text(id value) {
    return [value isKindOfClass:[NSString class]] ? value : nil;
}

static void *PlayerStatusContext = &PlayerStatusContext;

@interface SenkoViewController : UIViewController <UISearchBarDelegate, UITableViewDataSource, UITableViewDelegate>
@end

@implementation SenkoViewController {
    ZVLegacyClient *_client;
    UISearchBar *_searchBar;
    UITableView *_table;
    UILabel *_status;
    NSArray *_tracks;
    AVPlayer *_player;
    AVPlayerItem *_item;
    NSUInteger _searchRequest;
    NSUInteger _playRequest;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = @"Senko Flower";
    self.view.backgroundColor = [UIColor whiteColor];

    _searchBar = [[UISearchBar alloc] initWithFrame:CGRectZero];
    _searchBar.placeholder = @"Поиск треков";
    _searchBar.delegate = self;
    [self.view addSubview:_searchBar];

    _table = [[UITableView alloc] initWithFrame:CGRectZero style:UITableViewStylePlain];
    _table.dataSource = self;
    _table.delegate = self;
    [self.view addSubview:_table];

    _status = [[UILabel alloc] initWithFrame:CGRectZero];
    _status.font = [UIFont systemFontOfSize:13];
    _status.textColor = [UIColor darkGrayColor];
#if ZV_NETWORK_DIAGNOSTICS
    _status.numberOfLines = 4;
#else
    _status.numberOfLines = 2;
#endif
    [_status setTextAlignment:UITextAlignmentCenter];
    _status.text = @"Введите название песни или имя артиста";
    [self.view addSubview:_status];

    NSError *error = nil;
    NSURL *operations = [[NSBundle mainBundle] URLForResource:@"operations" withExtension:@"json"];
    _client = [[ZVLegacyClient alloc] initWithOperationsURL:operations error:&error];
    if (!_client) {
        _searchBar.userInteractionEnabled = NO;
        _status.text = error.localizedDescription;
    }
}

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    CGRect bounds = self.view.bounds;
    CGFloat width = CGRectGetWidth(bounds);
    CGFloat height = CGRectGetHeight(bounds);
    _searchBar.frame = CGRectMake(0, 0, width, 44);
    CGFloat statusHeight = _status.numberOfLines > 2 ? 72 : 44;
    _table.frame = CGRectMake(0, 44, width, MAX(0, height - 44 - statusHeight));
    _status.frame = CGRectMake(8, MAX(44, height - statusHeight), MAX(0, width - 16), statusHeight);
}

- (void)searchBarSearchButtonClicked:(UISearchBar *)searchBar {
    [searchBar resignFirstResponder];
    NSUInteger request = ++_searchRequest;
    _status.text = @"Поиск…";
    [_client searchTracks:searchBar.text limit:30 completion:^(NSDictionary *result, NSError *error) {
        if (request != _searchRequest) return;
        NSMutableArray *tracks = [NSMutableArray array];
        for (id row in [result objectForKey:@"tracks"]) {
            NSDictionary *track = TrackFields(row);
            if ([Text([track objectForKey:@"id"]) length]) [tracks addObject:track];
        }
        _tracks = [tracks copy];
        [_table reloadData];
        _status.text = error ? error.localizedDescription :
            (_tracks.count ? @"Выберите трек, чтобы послушать превью" : @"Треки не найдены");
    }];
}

- (NSInteger)tableView:(UITableView *)tableView numberOfRowsInSection:(NSInteger)section {
    return _tracks.count;
}

- (UITableViewCell *)tableView:(UITableView *)tableView cellForRowAtIndexPath:(NSIndexPath *)indexPath {
    UITableViewCell *cell = [tableView dequeueReusableCellWithIdentifier:@"Track"];
    if (!cell) {
        cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleSubtitle reuseIdentifier:@"Track"];
    }
    NSDictionary *track = [_tracks objectAtIndex:indexPath.row];
    cell.textLabel.text = Text([track objectForKey:@"title"]) ?: @"Без названия";
    NSMutableArray *artists = [NSMutableArray array];
    id rows = [track objectForKey:@"artists"];
    if ([rows isKindOfClass:[NSArray class]]) {
        for (id row in rows) {
            NSString *artist = Text([TrackFields(row) objectForKey:@"title"]);
            if (artist.length) [artists addObject:artist];
        }
    }
    cell.detailTextLabel.text = [artists componentsJoinedByString:@", "];
    return cell;
}

- (void)clearPlayer {
    if (_item) {
        [_item removeObserver:self forKeyPath:@"status" context:PlayerStatusContext];
        [[NSNotificationCenter defaultCenter] removeObserver:self name:AVPlayerItemDidPlayToEndTimeNotification object:_item];
        [[NSNotificationCenter defaultCenter] removeObserver:self name:AVPlayerItemFailedToPlayToEndTimeNotification object:_item];
    }
    [_player pause];
    _player = nil;
    _item = nil;
}

- (void)stopPreview {
    ++_playRequest;
    [self clearPlayer];
    self.navigationItem.rightBarButtonItem = nil;
    _status.text = @"Воспроизведение остановлено";
}

- (void)previewEnded:(NSNotification *)notification {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (notification.object != _item) return;
        [self clearPlayer];
        self.navigationItem.rightBarButtonItem = nil;
        NSError *error = [notification.userInfo objectForKey:AVPlayerItemFailedToPlayToEndTimeErrorKey];
        _status.text = error ? error.localizedDescription : @"Превью закончилось";
    });
}

- (void)observeValueForKeyPath:(NSString *)keyPath ofObject:(id)object
                       change:(NSDictionary *)change context:(void *)context {
    if (context != PlayerStatusContext) {
        [super observeValueForKeyPath:keyPath ofObject:object change:change context:context];
        return;
    }
    dispatch_async(dispatch_get_main_queue(), ^{
        if (object != _item) return;
        if (_item.status == AVPlayerItemStatusReadyToPlay) {
            _status.text = @"Играет превью";
        } else if (_item.status == AVPlayerItemStatusFailed) {
            NSError *error = _item.error;
            [self clearPlayer];
            self.navigationItem.rightBarButtonItem = nil;
            _status.text = error.localizedDescription ?: @"Не удалось воспроизвести превью";
        }
    });
}

- (void)tableView:(UITableView *)tableView didSelectRowAtIndexPath:(NSIndexPath *)indexPath {
    [tableView deselectRowAtIndexPath:indexPath animated:YES];
    [_searchBar resignFirstResponder];
    [self clearPlayer];
    NSString *trackID = Text([[_tracks objectAtIndex:indexPath.row] objectForKey:@"id"]);
    NSUInteger request = ++_playRequest;
    _status.text = @"Загрузка превью…";
    self.navigationItem.rightBarButtonItem =
        [[UIBarButtonItem alloc] initWithTitle:@"Стоп" style:UIBarButtonItemStylePlain
                                      target:self action:@selector(stopPreview)];
    [_client previewForTrack:trackID completion:^(NSURL *url, NSError *error) {
        if (request != _playRequest) return;
        if (!url) {
            self.navigationItem.rightBarButtonItem = nil;
            _status.text = error.localizedDescription;
            return;
        }
        _item = [AVPlayerItem playerItemWithURL:url];
        _player = [AVPlayer playerWithPlayerItem:_item];
        [[NSNotificationCenter defaultCenter] addObserver:self selector:@selector(previewEnded:)
                                                     name:AVPlayerItemDidPlayToEndTimeNotification object:_item];
        [[NSNotificationCenter defaultCenter] addObserver:self selector:@selector(previewEnded:)
                                                     name:AVPlayerItemFailedToPlayToEndTimeNotification object:_item];
        [_item addObserver:self forKeyPath:@"status" options:NSKeyValueObservingOptionInitial context:PlayerStatusContext];
        [_player play];
    }];
}

- (void)dealloc {
    [self clearPlayer];
}

@end

@interface SenkoAppDelegate : UIResponder <UIApplicationDelegate>
@property (nonatomic, strong) UIWindow *window;
@end

@implementation SenkoAppDelegate

- (BOOL)application:(UIApplication *)application didFinishLaunchingWithOptions:(NSDictionary *)options {
    self.window = [[UIWindow alloc] initWithFrame:[[UIScreen mainScreen] bounds]];
    self.window.rootViewController =
        [[UINavigationController alloc] initWithRootViewController:[[SenkoViewController alloc] init]];
    [self.window makeKeyAndVisible];
    return YES;
}

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass([SenkoAppDelegate class]));
    }
}

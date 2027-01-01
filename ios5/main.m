#import <UIKit/UIKit.h>
#import <AVFoundation/AVFoundation.h>
#import "SenkoSettingsViewController.h"
#import "ZVLegacyClient.h"

static NSDictionary *TrackFields(id value) {
    return [value isKindOfClass:[NSDictionary class]] ? value : nil;
}

static NSString *Text(id value) {
    return [value isKindOfClass:[NSString class]] ? value : nil;
}

static NSString *TrackTitle(NSDictionary *track) {
    NSString *title = [Text([track objectForKey:@"title"])
                       stringByTrimmingCharactersInSet:[NSCharacterSet whitespaceAndNewlineCharacterSet]];
    return title.length ? title : @"Без названия";
}

static NSString *TrackInitial(NSDictionary *track) {
    NSString *title = TrackTitle(track);
    if (![[NSCharacterSet letterCharacterSet] characterIsMember:[title characterAtIndex:0]]) return @"#";
    return [[title substringWithRange:[title rangeOfComposedCharacterSequenceAtIndex:0]] uppercaseString];
}

static NSString *TrackArtists(NSDictionary *track) {
    NSMutableArray *artists = [NSMutableArray array];
    id rows = [track objectForKey:@"artists"];
    if ([rows isKindOfClass:[NSArray class]]) {
        for (id row in rows) {
            NSString *artist = Text([TrackFields(row) objectForKey:@"title"]);
            if (artist.length) [artists addObject:artist];
        }
    }
    return artists.count ? [artists componentsJoinedByString:@", "] : @"Неизвестный артист";
}

static NSString *TrackSubtitle(NSDictionary *track) {
    NSString *artist = TrackArtists(track);
    NSString *album = Text([TrackFields([track objectForKey:@"release"]) objectForKey:@"title"]);
    if (!album.length || [album isEqualToString:TrackTitle(track)] || [album isEqualToString:artist]) return artist;
    return [NSString stringWithFormat:@"%@ — %@", artist, album];
}

static UIImage *BarBackground(CGFloat height, UIColor *top, UIColor *shine,
                              UIColor *body, UIColor *bottom) {
    CGSize size = CGSizeMake(1, height);
    UIGraphicsBeginImageContextWithOptions(size, YES, 0);
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGColorSpaceRef space = CGColorSpaceCreateDeviceRGB();
    NSArray *colors = @[(__bridge id)top.CGColor, (__bridge id)shine.CGColor,
                        (__bridge id)body.CGColor, (__bridge id)bottom.CGColor];
    CGFloat stops[] = {0, 0.49, 0.50, 1};
    CGGradientRef gradient = CGGradientCreateWithColors(space, (__bridge CFArrayRef)colors, stops);
    CGContextDrawLinearGradient(context, gradient, CGPointZero, CGPointMake(0, height), 0);
    CGGradientRelease(gradient);
    CGColorSpaceRelease(space);
    UIImage *image = UIGraphicsGetImageFromCurrentImageContext();
    UIGraphicsEndImageContext();
    return image;
}

static UIImage *StopImage(void) {
    UIGraphicsBeginImageContextWithOptions(CGSizeMake(30, 30), NO, 0);
    CGContextRef context = UIGraphicsGetCurrentContext();
    CGContextSetGrayFillColor(context, 0.74, 1);
    CGContextFillEllipseInRect(context, CGRectMake(0.5, 0.5, 29, 29));
    CGContextSetGrayFillColor(context, 0.95, 1);
    CGContextFillEllipseInRect(context, CGRectMake(1.5, 1.5, 27, 27));
    CGContextSaveGState(context);
    CGContextAddEllipseInRect(context, CGRectMake(4, 4, 22, 22));
    CGContextClip(context);
    [BarBackground(22, [UIColor whiteColor], [UIColor colorWithWhite:0.91 alpha:1],
                   [UIColor colorWithWhite:0.87 alpha:1], [UIColor colorWithWhite:0.76 alpha:1])
        drawInRect:CGRectMake(4, 4, 22, 22)];
    CGContextRestoreGState(context);
    CGContextSetGrayStrokeColor(context, 0.67, 1);
    CGContextStrokeEllipseInRect(context, CGRectMake(4.5, 4.5, 21, 21));
    CGContextSetGrayFillColor(context, 1, 0.9);
    CGContextFillRect(context, CGRectMake(11, 12, 8, 8));
    CGContextSetGrayFillColor(context, 0.35, 1);
    CGContextFillRect(context, CGRectMake(11, 11, 8, 8));
    UIImage *image = UIGraphicsGetImageFromCurrentImageContext();
    UIGraphicsEndImageContext();
    return image;
}

static void *PlayerStatusContext = &PlayerStatusContext;

typedef enum {
    SenkoSearchInitial,
    SenkoSearchLoading,
    SenkoSearchResults,
    SenkoSearchEmpty,
    SenkoSearchError
} SenkoSearchState;

@interface SenkoViewController : UIViewController <UISearchBarDelegate, UITableViewDataSource, UITableViewDelegate>
@end

@implementation SenkoViewController {
    ZVLegacyClient *_client;
    UISearchBar *_searchBar;
    UITableView *_table;
    UIImage *_resultsHeaderBackground;
    UIImage *_stopImage;
    UIBarButtonItem *_sortItem;
    BOOL _alphabetical;
    NSArray *_sections;
    NSArray *_sectionTitles;
    UIScrollView *_searchStatus;
    UIActivityIndicatorView *_activity;
    UILabel *_searchTitle;
    UILabel *_searchMessage;
    UIButton *_retryButton;
    UIToolbar *_previewBar;
    UIControl *_previewText;
    UILabel *_previewTrack;
    UILabel *_previewStatus;
    UIBarButtonItem *_previewStatusItem;
    UIBarButtonItem *_previewSpace;
    UIBarButtonItem *_stopItem;
    NSArray *_tracks;
    SenkoSearchState _searchState;
    NSString *_submittedQuery;
    NSError *_searchError;
    NSString *_previewMessage;
    NSString *_previewTitle;
    NSString *_previewArtist;
    NSString *_activeTrackID;
    BOOL _playbackError;
    CGRect _keyboardFrame;
#if SENKO_UI_FIXTURE
    UISegmentedControl *_examples;
    BOOL _fixtureFailed;
#endif
    AVPlayer *_player;
    AVPlayerItem *_item;
    id _playbackObserver;
    NSArray *_fullStreams;
    NSURL *_previewURL;
    NSUInteger _nextFullStream;
    NSUInteger _bufferingRequest;
    CMTime _lastPlaybackTime;
    BOOL _playingPreview;
    BOOL _playbackStarted;
    BOOL _playbackWaiting;
    NSUInteger _searchRequest;
    NSUInteger _playRequest;
}

- (void)viewDidLoad {
    [super viewDidLoad];
    self.title = @"Треки";
    self.view.backgroundColor = [UIColor whiteColor];
    self.navigationItem.leftBarButtonItem =
        [[UIBarButtonItem alloc] initWithTitle:@"Настройки" style:UIBarButtonItemStyleBordered
                                      target:self action:@selector(openSettings)];
    self.navigationItem.backBarButtonItem =
        [[UIBarButtonItem alloc] initWithTitle:@"Треки" style:UIBarButtonItemStyleBordered
                                      target:nil action:NULL];
    _sortItem = [[UIBarButtonItem alloc] initWithTitle:@"А–Я" style:UIBarButtonItemStyleBordered
                                             target:self action:@selector(toggleOrder)];

    _searchBar = [[UISearchBar alloc] initWithFrame:CGRectZero];
#if SENKO_UI_FIXTURE
    _searchBar.placeholder = @"Тестовый поиск";
#else
    _searchBar.placeholder = @"Название трека или артист";
#endif
    _searchBar.text = _submittedQuery;
    _searchBar.delegate = self;
    _searchBar.autocapitalizationType = UITextAutocapitalizationTypeNone;
    _searchBar.autocorrectionType = UITextAutocorrectionTypeNo;
    _searchBar.tintColor = [UIColor colorWithRed:0.52 green:0.59 blue:0.66 alpha:1];
    [self.view addSubview:_searchBar];

    _table = [[UITableView alloc] initWithFrame:CGRectZero style:UITableViewStylePlain];
    _table.dataSource = self;
    _table.delegate = self;
    _table.rowHeight = 46;
    _table.sectionHeaderHeight = 22;
    _table.sectionIndexMinimumDisplayRowCount = 8;
    _table.separatorColor = [UIColor colorWithWhite:0.78 alpha:1];
    _table.tableFooterView = [[UIView alloc] initWithFrame:CGRectZero];
    _resultsHeaderBackground = BarBackground(22,
        [UIColor colorWithRed:0.64 green:0.69 blue:0.73 alpha:1],
        [UIColor colorWithRed:0.59 green:0.64 blue:0.69 alpha:1],
        [UIColor colorWithRed:0.56 green:0.61 blue:0.66 alpha:1],
        [UIColor colorWithRed:0.50 green:0.56 blue:0.62 alpha:1]);
    [self.view addSubview:_table];

    _searchStatus = [[UIScrollView alloc] initWithFrame:CGRectZero];
    _searchStatus.backgroundColor = [UIColor groupTableViewBackgroundColor];
    _searchStatus.scrollsToTop = NO;
    [self.view addSubview:_searchStatus];

    _activity = [[UIActivityIndicatorView alloc] initWithActivityIndicatorStyle:UIActivityIndicatorViewStyleGray];
    [_searchStatus addSubview:_activity];

    _searchTitle = [[UILabel alloc] initWithFrame:CGRectZero];
    _searchTitle.font = [UIFont boldSystemFontOfSize:18];
    _searchTitle.numberOfLines = 0;
    _searchTitle.lineBreakMode = UILineBreakModeWordWrap;
    _searchTitle.textAlignment = UITextAlignmentCenter;
    _searchTitle.backgroundColor = [UIColor clearColor];
    _searchTitle.textColor = [UIColor colorWithRed:0.24 green:0.30 blue:0.39 alpha:1];
    _searchTitle.shadowColor = [UIColor whiteColor];
    _searchTitle.shadowOffset = CGSizeMake(0, 1);
    [_searchStatus addSubview:_searchTitle];

    _searchMessage = [[UILabel alloc] initWithFrame:CGRectZero];
    _searchMessage.font = [UIFont systemFontOfSize:14];
    _searchMessage.textColor = [UIColor darkGrayColor];
    _searchMessage.textAlignment = UITextAlignmentCenter;
    _searchMessage.backgroundColor = [UIColor clearColor];
    _searchMessage.numberOfLines = 0;
    _searchMessage.lineBreakMode = UILineBreakModeWordWrap;
    [_searchStatus addSubview:_searchMessage];

    _retryButton = [UIButton buttonWithType:UIButtonTypeRoundedRect];
    [_retryButton setTitle:@"Повторить поиск" forState:UIControlStateNormal];
    [_retryButton addTarget:self action:@selector(retrySearch) forControlEvents:UIControlEventTouchUpInside];
    [_searchStatus addSubview:_retryButton];

#if SENKO_UI_FIXTURE
    _examples = [[UISegmentedControl alloc] initWithItems:@[@"тест", @"сбой", @"пусто"]];
    _examples.momentary = YES;
    [_examples addTarget:self action:@selector(runExample:) forControlEvents:UIControlEventValueChanged];
    [_searchStatus addSubview:_examples];
#endif

    _previewBar = [[UIToolbar alloc] initWithFrame:CGRectZero];
    _previewBar.barStyle = UIBarStyleBlack;
    _previewBar.translucent = NO;
    [_previewBar setBackgroundImage:BarBackground(48, [UIColor colorWithWhite:0.24 alpha:1],
        [UIColor colorWithWhite:0.16 alpha:1], [UIColor colorWithWhite:0.09 alpha:1], [UIColor blackColor])
                 forToolbarPosition:UIToolbarPositionAny barMetrics:UIBarMetricsDefault];
    [self.view addSubview:_previewBar];

    _previewText = [[UIControl alloc] initWithFrame:CGRectZero];
    _previewText.isAccessibilityElement = YES;
    [_previewText addTarget:self action:@selector(showCurrentTrack) forControlEvents:UIControlEventTouchUpInside];
    _previewTrack = [[UILabel alloc] initWithFrame:CGRectZero];
    _previewTrack.font = [UIFont boldSystemFontOfSize:16];
    _previewTrack.textColor = [UIColor whiteColor];
    _previewTrack.backgroundColor = [UIColor clearColor];
    _previewTrack.lineBreakMode = UILineBreakModeTailTruncation;
    [_previewText addSubview:_previewTrack];
    _previewStatus = [[UILabel alloc] initWithFrame:CGRectZero];
    _previewStatus.font = [UIFont systemFontOfSize:13];
    _previewStatus.textColor = [UIColor colorWithWhite:0.85 alpha:1];
    _previewStatus.backgroundColor = [UIColor clearColor];
    _previewStatus.lineBreakMode = UILineBreakModeTailTruncation;
    [_previewText addSubview:_previewStatus];
    _previewStatusItem = [[UIBarButtonItem alloc] initWithCustomView:_previewText];
    _previewSpace = [[UIBarButtonItem alloc] initWithBarButtonSystemItem:UIBarButtonSystemItemFlexibleSpace
                                                                target:nil action:NULL];
    _stopItem = [[UIBarButtonItem alloc] initWithTitle:@"Стоп" style:UIBarButtonItemStyleBordered
                                             target:self action:@selector(stopPreview)];
    _previewBar.items = @[_previewStatusItem, _previewSpace, _stopItem];

    [self updateSearchStatus];
    [self updatePreviewBar];
}

- (void)openSettings {
    [_searchBar resignFirstResponder];
#if !SENKO_UI_FIXTURE
    [self prepareClient:NULL];
#endif
    SenkoSettingsViewController *settings = [[SenkoSettingsViewController alloc] initWithClient:_client];
    [self.navigationController pushViewController:settings animated:YES];
}

- (BOOL)prepareClient:(NSError **)error {
    if (!_client) {
        NSURL *operations = [[NSBundle mainBundle] URLForResource:@"operations" withExtension:@"json"];
        _client = [[ZVLegacyClient alloc] initWithOperationsURL:operations error:error];
    }
    return _client != nil;
}

- (void)viewWillAppear:(BOOL)animated {
    [super viewWillAppear:animated];
    _keyboardFrame = CGRectNull;
    [self.view setNeedsLayout];
    [[NSNotificationCenter defaultCenter] addObserver:self selector:@selector(keyboardChanged:)
                                                 name:UIKeyboardWillChangeFrameNotification object:nil];
}

- (void)viewWillDisappear:(BOOL)animated {
    [super viewWillDisappear:animated];
    [[NSNotificationCenter defaultCenter] removeObserver:self name:UIKeyboardWillChangeFrameNotification object:nil];
}

- (void)keyboardChanged:(NSNotification *)notification {
    _keyboardFrame = [[notification.userInfo objectForKey:UIKeyboardFrameEndUserInfoKey] CGRectValue];
    NSTimeInterval duration = [[notification.userInfo objectForKey:UIKeyboardAnimationDurationUserInfoKey] doubleValue];
    NSUInteger curve = [[notification.userInfo objectForKey:UIKeyboardAnimationCurveUserInfoKey] unsignedIntegerValue];
    [UIView animateWithDuration:duration delay:0
                        options:(curve << 16) | UIViewAnimationOptionBeginFromCurrentState
                     animations:^{
        [self.view setNeedsLayout];
        [self.view layoutIfNeeded];
    } completion:nil];
}

- (void)viewDidLayoutSubviews {
    [super viewDidLayoutSubviews];
    CGRect bounds = self.view.bounds;
    CGFloat width = CGRectGetWidth(bounds);
    CGFloat height = CGRectGetHeight(bounds);
    if (!CGRectIsNull(_keyboardFrame) && self.view.window) {
        CGRect inWindow = [self.view.window convertRect:_keyboardFrame fromWindow:nil];
        CGRect keyboard = [self.view convertRect:inWindow fromView:self.view.window];
        CGRect overlap = CGRectIntersection(bounds, keyboard);
        if (!CGRectIsNull(overlap) && CGRectGetMaxY(overlap) >= height) {
            height = CGRectGetMinY(overlap);
        }
    }

    CGFloat searchHeight = 44;
    _searchBar.frame = CGRectMake(0, 0, width, searchHeight);
    CGRect content = CGRectMake(0, searchHeight, width, MAX(0, height - searchHeight));
    CGFloat previewHeight = _previewBar.hidden ? 0 : 48;
    content.size.height = MAX(0, content.size.height - previewHeight);
    _table.frame = content;
    _searchStatus.frame = content;
    _previewBar.frame = CGRectMake(0, CGRectGetMaxY(content), width, previewHeight);
    if (!_previewBar.hidden) {
        CGFloat textWidth = MAX(0, width - 104);
        _previewStatusItem.width = textWidth;
        _previewText.bounds = CGRectMake(0, 0, textWidth, 44);
        _previewTrack.frame = CGRectMake(0, 3, textWidth, 22);
        _previewStatus.frame = CGRectMake(0, 25, textWidth, 16);
        [_previewBar setNeedsLayout];
    }

    CGFloat panelWidth = MIN(420, MAX(0, width - 32));
    CGFloat left = floor((width - panelWidth) / 2);
    BOOL compact = content.size.height < 130;
    CGFloat top = compact ? 6 : (content.size.height >= 300 ? 36 : 12);
    if (_searchState == SenkoSearchLoading) {
        _activity.center = CGPointMake(floor(width / 2), top + 10);
        top += 30;
    }
    CGSize titleSize = [_searchTitle.text sizeWithFont:_searchTitle.font
                                   constrainedToSize:CGSizeMake(panelWidth, CGFLOAT_MAX)
                                       lineBreakMode:UILineBreakModeWordWrap];
    _searchTitle.frame = CGRectMake(left, top, panelWidth, MAX(24, ceil(titleSize.height)));
    CGSize messageSize = [_searchMessage.text sizeWithFont:_searchMessage.font
                                       constrainedToSize:CGSizeMake(panelWidth, CGFLOAT_MAX)
                                           lineBreakMode:UILineBreakModeWordWrap];
    _searchMessage.frame = CGRectMake(left, CGRectGetMaxY(_searchTitle.frame) + (compact ? 3 : 6),
                                      panelWidth, ceil(messageSize.height));
    top = CGRectGetMaxY(_searchMessage.frame);
    if (!_retryButton.hidden) {
        CGFloat buttonWidth = MIN(180, panelWidth);
        _retryButton.frame = CGRectMake(floor((width - buttonWidth) / 2), top + (compact ? 6 : 12), buttonWidth, 44);
        top = CGRectGetMaxY(_retryButton.frame);
    }
#if SENKO_UI_FIXTURE
    if (!_examples.hidden) {
        _examples.frame = CGRectMake(left, top + (compact ? 6 : 14), panelWidth, 44);
        top = CGRectGetMaxY(_examples.frame);
    }
#endif
    _searchStatus.contentSize = CGSizeMake(width, top + (compact ? 6 : 12));
}

- (void)updateSearchStatus {
    _table.hidden = _searchState != SenkoSearchResults;
    _searchStatus.hidden = !_table.hidden;
    _retryButton.hidden = _searchState != SenkoSearchError;
    self.navigationItem.rightBarButtonItem = _tracks.count > 1 ? _sortItem : nil;
#if SENKO_UI_FIXTURE
    _examples.hidden = _searchState != SenkoSearchInitial;
#endif
    [_activity stopAnimating];
    _searchTitle.text = nil;
    _searchMessage.text = nil;
    switch (_searchState) {
        case SenkoSearchInitial:
            _searchTitle.text = @"Поиск по каталогу";
#if SENKO_UI_FIXTURE
            _searchMessage.text = @"Введите запрос или выберите пример.";
#else
            _searchMessage.text = @"Введите название песни или имя артиста.";
#endif
            break;
        case SenkoSearchLoading:
            _searchTitle.text = @"Ищем треки…";
            [_activity startAnimating];
            break;
        case SenkoSearchResults:
            break;
        case SenkoSearchEmpty:
            _searchTitle.text = @"Треки не найдены";
            _searchMessage.text = @"Попробуйте другое название или имя артиста.";
            break;
        case SenkoSearchError:
            _searchTitle.text = @"Не удалось выполнить поиск";
            _searchMessage.text = _searchError.localizedDescription ?: @"Попробуйте отправить запрос ещё раз.";
            break;
    }
    _searchStatus.contentOffset = CGPointZero;
    [self.view setNeedsLayout];
}

#if SENKO_UI_FIXTURE
- (void)runExample:(UISegmentedControl *)sender {
    if (sender.selectedSegmentIndex == UISegmentedControlNoSegment) return;
    [self searchForQuery:[sender titleForSegmentAtIndex:sender.selectedSegmentIndex]];
}
#endif

- (void)searchBar:(UISearchBar *)searchBar textDidChange:(NSString *)searchText {
    if (![[searchText stringByTrimmingCharactersInSet:[NSCharacterSet whitespaceAndNewlineCharacterSet]] length]) {
        ++_searchRequest;
        _submittedQuery = nil;
        _searchError = nil;
        [self setResults:nil];
        _searchState = SenkoSearchInitial;
        [self updateSearchStatus];
    }
}

- (void)searchBarTextDidBeginEditing:(UISearchBar *)searchBar {
    [searchBar setShowsCancelButton:YES animated:YES];
}

- (void)searchBarTextDidEndEditing:(UISearchBar *)searchBar {
    [searchBar setShowsCancelButton:NO animated:YES];
    searchBar.text = _submittedQuery;
}

- (void)searchBarCancelButtonClicked:(UISearchBar *)searchBar {
    [searchBar resignFirstResponder];
}

- (void)searchBarSearchButtonClicked:(UISearchBar *)searchBar {
    NSString *query = [searchBar.text stringByTrimmingCharactersInSet:[NSCharacterSet whitespaceAndNewlineCharacterSet]];
    if (!query.length) {
        [searchBar resignFirstResponder];
        return;
    }
    [self searchForQuery:query];
}

- (void)retrySearch {
    if (_searchState == SenkoSearchError && _submittedQuery.length) {
        [self searchForQuery:_submittedQuery];
    }
}

- (void)searchForQuery:(NSString *)query {
    _submittedQuery = [query copy];
    [_searchBar resignFirstResponder];
    _searchBar.text = _submittedQuery;
    NSUInteger request = ++_searchRequest;
    _searchError = nil;
    [self setResults:nil];
    _searchState = SenkoSearchLoading;
    [self updateSearchStatus];

    ZVResult completion = ^(NSDictionary *result, NSError *error) {
        if (request != _searchRequest) return;
        _searchError = error;
        if (error) {
            _searchState = SenkoSearchError;
            [self updateSearchStatus];
            return;
        }
        NSMutableArray *tracks = [NSMutableArray array];
        for (id row in [result objectForKey:@"tracks"]) {
            NSDictionary *track = TrackFields(row);
            if ([Text([track objectForKey:@"id"]) length]) [tracks addObject:track];
        }
        [self setResults:tracks];
        _searchState = _tracks.count ? SenkoSearchResults : SenkoSearchEmpty;
        [self updateSearchStatus];
    };
#if SENKO_UI_FIXTURE
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 1 * NSEC_PER_SEC), dispatch_get_main_queue(), ^{
        if (request != _searchRequest) return;
        NSString *example = [query lowercaseString];
        if ([example isEqualToString:@"сбой"] && !_fixtureFailed) {
            _fixtureFailed = YES;
            completion(nil, [NSError errorWithDomain:@"SenkoUIFixture" code:1
                                            userInfo:@{NSLocalizedDescriptionKey: @"Тестовый каталог временно недоступен."}]);
            return;
        }
        NSArray *tracks = @[];
        if ([example isEqualToString:@"тест"] || [example isEqualToString:@"сбой"]) {
            tracks = @[
                @{@"id": @"test-1", @"title": @"Первый тестовый трек", @"artists": @[@{@"title": @"Артист 1"}]},
                @{@"id": @"test-2", @"title": @"Второй тестовый трек", @"artists": @[@{@"title": @"Артист 2"}]}
            ];
        }
        completion(@{@"tracks": tracks}, nil);
    });
#else
    NSError *error = nil;
    if (![self prepareClient:&error]) {
        completion(nil, error ?: [NSError errorWithDomain:@"SenkoSearch" code:1 userInfo:nil]);
        return;
    }
    [_client searchTracks:query limit:30 completion:completion];
#endif
}

- (void)setResults:(NSArray *)tracks {
    _tracks = [tracks copy];
    [self rebuildSections];
}

- (void)toggleOrder {
    [_searchBar resignFirstResponder];
    _alphabetical = !_alphabetical;
    [self rebuildSections];
}

- (void)rebuildSections {
    // Keep the catalogue ranking intact so switching back never needs a network request.
    _sectionTitles = nil;
    _sections = _tracks.count ? @[_tracks] : nil;
    if (_alphabetical && _tracks.count > 1) {
        NSMutableDictionary *groups = [NSMutableDictionary dictionary];
        for (NSDictionary *track in _tracks) {
            NSString *key = TrackInitial(track);
            NSMutableArray *rows = [groups objectForKey:key];
            if (!rows) {
                rows = [NSMutableArray array];
                [groups setObject:rows forKey:key];
            }
            [rows addObject:track];
        }
        NSMutableArray *titles = [[groups allKeys] mutableCopy];
        [titles removeObject:@"#"];
        [titles sortUsingSelector:@selector(localizedStandardCompare:)];
        if ([groups objectForKey:@"#"]) [titles addObject:@"#"];
        NSMutableArray *sections = [NSMutableArray arrayWithCapacity:titles.count];
        for (NSString *title in titles) {
            NSMutableArray *rows = [groups objectForKey:title];
            [rows sortUsingComparator:^NSComparisonResult(NSDictionary *first, NSDictionary *second) {
                return [TrackTitle(first) localizedStandardCompare:TrackTitle(second)];
            }];
            [sections addObject:rows];
        }
        _sectionTitles = titles;
        _sections = sections;
    }
    _sortItem.title = _alphabetical ? @"По запросу" : @"А–Я";
    _sortItem.accessibilityLabel = _alphabetical ? @"Вернуть порядок поиска" : @"По алфавиту";
    [_table reloadData];
    _table.contentOffset = CGPointZero;
    [self updatePreviewBar];
}

- (NSDictionary *)trackAtIndexPath:(NSIndexPath *)indexPath {
    if (!indexPath || indexPath.section >= (NSInteger)_sections.count) return nil;
    NSArray *rows = [_sections objectAtIndex:indexPath.section];
    return indexPath.row < (NSInteger)rows.count ? [rows objectAtIndex:indexPath.row] : nil;
}

- (NSIndexPath *)currentTrackPath {
    if (!_activeTrackID) return nil;
    for (NSUInteger section = 0; section < _sections.count; section++) {
        NSArray *rows = [_sections objectAtIndex:section];
        for (NSUInteger row = 0; row < rows.count; row++) {
            if ([_activeTrackID isEqualToString:[[rows objectAtIndex:row] objectForKey:@"id"]]) {
                return [NSIndexPath indexPathForRow:row inSection:section];
            }
        }
    }
    return nil;
}

- (NSInteger)numberOfSectionsInTableView:(UITableView *)tableView {
    return _sections.count;
}

- (NSInteger)tableView:(UITableView *)tableView numberOfRowsInSection:(NSInteger)section {
    return [[_sections objectAtIndex:section] count];
}

- (NSArray *)sectionIndexTitlesForTableView:(UITableView *)tableView {
    if (_sectionTitles.count < 2 || _tracks.count < tableView.sectionIndexMinimumDisplayRowCount) return nil;
    return [@[UITableViewIndexSearch] arrayByAddingObjectsFromArray:_sectionTitles];
}

- (NSInteger)tableView:(UITableView *)tableView sectionForSectionIndexTitle:(NSString *)title atIndex:(NSInteger)index {
    if (index == 0) {
        [_searchBar becomeFirstResponder];
        return 0;
    }
    return index - 1;
}

- (UIView *)tableView:(UITableView *)tableView viewForHeaderInSection:(NSInteger)section {
    CGFloat width = CGRectGetWidth(tableView.bounds);
    CGFloat height = tableView.sectionHeaderHeight;
    UIImageView *background = [[UIImageView alloc] initWithImage:_resultsHeaderBackground];
    background.frame = CGRectMake(0, 0, width, height);
    UILabel *label = [[UILabel alloc] initWithFrame:CGRectMake(10, 0, width - 20, height)];
    label.autoresizingMask = UIViewAutoresizingFlexibleWidth;
    label.text = _sectionTitles ? [_sectionTitles objectAtIndex:section] : @"Результаты поиска";
    label.font = [UIFont boldSystemFontOfSize:_sectionTitles ? 18 : 15];
    label.textColor = [UIColor whiteColor];
    label.backgroundColor = [UIColor clearColor];
    label.shadowColor = [UIColor colorWithWhite:0 alpha:0.55];
    label.shadowOffset = CGSizeMake(0, 1);
    label.isAccessibilityElement = YES;
    background.userInteractionEnabled = YES;
    [background addSubview:label];
    return background;
}

- (void)updateTrackCell:(UITableViewCell *)cell atIndexPath:(NSIndexPath *)indexPath {
    NSDictionary *track = [self trackAtIndexPath:indexPath];
    BOOL active = [_activeTrackID isEqualToString:Text([track objectForKey:@"id"])];
    if (active && !cell.accessoryView) {
        if (!_stopImage) _stopImage = StopImage();
        UIButton *stop = [UIButton buttonWithType:UIButtonTypeCustom];
        stop.frame = CGRectMake(0, 0, 44, 44);
        [stop setImage:_stopImage forState:UIControlStateNormal];
        [stop addTarget:self action:@selector(stopPreview) forControlEvents:UIControlEventTouchUpInside];
        stop.accessibilityLabel = @"Остановить воспроизведение";
        cell.accessoryView = stop;
    } else if (!active) {
        cell.accessoryView = nil;
    }
    cell.accessibilityValue = active ? @"В плеере" : nil;
    cell.accessibilityHint = active ? @"Остановить воспроизведение" : @"Слушать трек";
}

- (UITableViewCell *)tableView:(UITableView *)tableView cellForRowAtIndexPath:(NSIndexPath *)indexPath {
    UITableViewCell *cell = [tableView dequeueReusableCellWithIdentifier:@"Track"];
    if (!cell) {
        cell = [[UITableViewCell alloc] initWithStyle:UITableViewCellStyleSubtitle reuseIdentifier:@"Track"];
        cell.textLabel.font = [UIFont boldSystemFontOfSize:18];
        cell.detailTextLabel.font = [UIFont systemFontOfSize:14];
        cell.detailTextLabel.textColor = [UIColor colorWithWhite:0.42 alpha:1];
        cell.textLabel.lineBreakMode = UILineBreakModeTailTruncation;
        cell.detailTextLabel.lineBreakMode = UILineBreakModeTailTruncation;
    }
    NSDictionary *track = [self trackAtIndexPath:indexPath];
    cell.textLabel.text = TrackTitle(track);
    cell.detailTextLabel.text = TrackSubtitle(track);
    [self updateTrackCell:cell atIndexPath:indexPath];
    return cell;
}

- (void)updateActiveTrack:(NSString *)trackID {
    _activeTrackID = [trackID copy];
    for (NSIndexPath *indexPath in [_table indexPathsForVisibleRows]) {
        [self updateTrackCell:[_table cellForRowAtIndexPath:indexPath] atIndexPath:indexPath];
    }
}

- (void)clearPlayer {
    ++_bufferingRequest;
    _playbackWaiting = NO;
    if (_playbackObserver) {
        [_player removeTimeObserver:_playbackObserver];
        _playbackObserver = nil;
    }
    if (_item) {
        [_item removeObserver:self forKeyPath:@"status" context:PlayerStatusContext];
        [_item removeObserver:self forKeyPath:@"playbackBufferEmpty" context:PlayerStatusContext];
        [[NSNotificationCenter defaultCenter] removeObserver:self name:AVPlayerItemDidPlayToEndTimeNotification object:_item];
        [[NSNotificationCenter defaultCenter] removeObserver:self name:AVPlayerItemFailedToPlayToEndTimeNotification object:_item];
    }
    [_player pause];
    _player = nil;
    _item = nil;
}

- (void)showPreviewMessage:(NSString *)message {
    _previewMessage = message;
    [self updatePreviewBar];
    [self.view setNeedsLayout];
}

- (void)updatePreviewBar {
    _previewBar.hidden = !_previewTitle;
    if (_previewBar.hidden) return;
    _previewTrack.text = _previewTitle;
    _previewStatus.text = _playbackError ? @"Ошибка · Подробнее…"
        : [NSString stringWithFormat:@"%@ · %@", _previewMessage, _previewArtist];
    _stopItem.title = _playbackError ? @"Закрыть" : @"Стоп";
    _stopItem.accessibilityLabel = _playbackError ? @"Закрыть панель плеера" : @"Остановить воспроизведение";
    _previewText.enabled = _playbackError || [self currentTrackPath] != nil;
    _previewText.accessibilityTraits = _previewText.enabled ? UIAccessibilityTraitButton : UIAccessibilityTraitStaticText;
    _previewText.accessibilityLabel = [NSString stringWithFormat:@"%@, %@", _previewTitle, _previewStatus.text];
    _previewText.accessibilityHint = _playbackError ? @"Показать причину ошибки"
        : (_previewText.enabled ? @"К текущему треку в списке" : nil);
}

- (void)showCurrentTrack {
    [_searchBar resignFirstResponder];
    if (_playbackError) {
        [[[UIAlertView alloc] initWithTitle:_previewTitle message:_previewMessage delegate:nil
                          cancelButtonTitle:@"Закрыть" otherButtonTitles:nil] show];
        return;
    }
    NSIndexPath *path = [self currentTrackPath];
    if (path) [_table scrollToRowAtIndexPath:path atScrollPosition:UITableViewScrollPositionMiddle animated:YES];
}

- (void)stopPreview {
    ++_playRequest;
    [self clearPlayer];
    _fullStreams = nil;
    _previewURL = nil;
    _previewTitle = nil;
    _previewArtist = nil;
    _playbackError = NO;
    [self updateActiveTrack:nil];
    [self showPreviewMessage:nil];
}

- (void)showPlaybackError:(NSString *)message {
    _fullStreams = nil;
    _previewURL = nil;
    _previewArtist = nil;
    _playbackError = YES;
    [self updateActiveTrack:nil];
    [self showPreviewMessage:message];
}

- (void)playbackFailed:(NSError *)error {
#if ZV_NETWORK_DIAGNOSTICS
    NSLog(@"[SenkoPlayback] %@ · %@ %ld", _playingPreview ? @"preview" : @"full",
          error ? error.domain : @"buffer timeout", (long)error.code);
#endif
    BOOL tryNext = !_playbackStarted && (_nextFullStream < _fullStreams.count || _previewURL);
    [self clearPlayer];
    if (tryNext) {
        [self playNextStream];
        return;
    }
    if (!error) {
        [self showPlaybackError:@"Сервер долго не присылает аудио"];
    } else {
        [self showPlaybackError:_playingPreview ? @"Не удалось воспроизвести превью"
                                                : @"Не удалось воспроизвести трек"];
    }
}

- (void)waitForPlayback {
    if (_playbackWaiting) return;
    _playbackWaiting = YES;
    [self showPreviewMessage:_playbackStarted ? @"Буферизация…"
                            : (_playingPreview ? @"Загрузка превью…" : @"Загрузка трека…")];
    NSUInteger request = ++_bufferingRequest;
    __weak SenkoViewController *weakSelf = self;
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, 20 * NSEC_PER_SEC), dispatch_get_main_queue(), ^{
        SenkoViewController *controller = weakSelf;
        if (controller && request == controller->_bufferingRequest && controller->_playbackWaiting) {
            [controller playbackFailed:nil];
        }
    });
}

- (void)playNextStream {
    _playingPreview = _nextFullStream >= _fullStreams.count;
    NSURL *url = _playingPreview ? _previewURL : [_fullStreams objectAtIndex:_nextFullStream++];
    if (_playingPreview) _previewURL = nil;
    _playbackStarted = NO;
    _lastPlaybackTime = kCMTimeZero;
    _item = [AVPlayerItem playerItemWithURL:url];
    _player = [AVPlayer playerWithPlayerItem:_item];
    [[NSNotificationCenter defaultCenter] addObserver:self selector:@selector(previewEnded:)
                                                 name:AVPlayerItemDidPlayToEndTimeNotification object:_item];
    [[NSNotificationCenter defaultCenter] addObserver:self selector:@selector(previewEnded:)
                                                 name:AVPlayerItemFailedToPlayToEndTimeNotification object:_item];
    [_item addObserver:self forKeyPath:@"status" options:NSKeyValueObservingOptionInitial context:PlayerStatusContext];
    [_item addObserver:self forKeyPath:@"playbackBufferEmpty" options:0 context:PlayerStatusContext];
    __weak SenkoViewController *weakSelf = self;
    __weak AVPlayerItem *observedItem = _item;
    _playbackObserver = [_player addPeriodicTimeObserverForInterval:CMTimeMake(1, 4)
                                                             queue:dispatch_get_main_queue()
                                                        usingBlock:^(CMTime time) {
        SenkoViewController *controller = weakSelf;
        AVPlayerItem *item = observedItem;
        if (controller && item && item == controller->_item &&
            CMTimeCompare(time, controller->_lastPlaybackTime) > 0) {
            controller->_lastPlaybackTime = time;
            if (controller->_playbackWaiting) {
                controller->_playbackStarted = YES;
                controller->_playbackWaiting = NO;
                ++controller->_bufferingRequest;
                [controller showPreviewMessage:controller->_playingPreview ? @"Играет превью" : @"Играет трек"];
            }
        }
    }];
    [self waitForPlayback];
    [_player play];
}

- (void)previewEnded:(NSNotification *)notification {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (notification.object != _item) return;
        NSError *error = [notification.userInfo objectForKey:AVPlayerItemFailedToPlayToEndTimeErrorKey];
        if ([notification.name isEqualToString:AVPlayerItemFailedToPlayToEndTimeNotification]) {
            [self playbackFailed:error ?: _item.error];
        } else {
            [self stopPreview];
        }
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
        if (_item.status == AVPlayerItemStatusFailed) {
            [self playbackFailed:_item.error];
        } else if ([keyPath isEqualToString:@"playbackBufferEmpty"] && _item.playbackBufferEmpty) {
            [self waitForPlayback];
        }
    });
}

- (void)tableView:(UITableView *)tableView didSelectRowAtIndexPath:(NSIndexPath *)indexPath {
    [tableView deselectRowAtIndexPath:indexPath animated:YES];
    [_searchBar resignFirstResponder];
    NSDictionary *track = [self trackAtIndexPath:indexPath];
    NSString *trackID = Text([track objectForKey:@"id"]);
    if (!trackID.length) return;
    if ([_activeTrackID isEqualToString:trackID]) {
        [self stopPreview];
        return;
    }
    [self clearPlayer];
    _fullStreams = nil;
    _previewURL = nil;
    _playbackError = NO;
    [self updateActiveTrack:trackID];
    _previewTitle = TrackTitle(track);
    _previewArtist = TrackArtists(track);
    NSUInteger request = ++_playRequest;
#if SENKO_UI_FIXTURE
    [self showPreviewMessage:@"Загрузка превью…"];
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, NSEC_PER_SEC), dispatch_get_main_queue(), ^{
        if (request == _playRequest) [self showPreviewMessage:@"Тестовое превью"];
    });
#else
    [self showPreviewMessage:@"Получаем ссылку…"];
    [_client streamsForTrack:trackID completion:^(NSArray *fullStreams, NSURL *preview, NSError *error) {
        if (request != _playRequest) return;
        if (error || (!fullStreams.count && !preview)) {
            [self showPlaybackError:error.localizedDescription ?: @"Поток недоступен"];
            return;
        }
        _fullStreams = fullStreams;
        _nextFullStream = 0;
        _previewURL = preview;
        [self playNextStream];
    }];
#endif
    [self.view layoutIfNeeded];
    [tableView scrollToRowAtIndexPath:indexPath atScrollPosition:UITableViewScrollPositionNone animated:YES];
}

- (void)dealloc {
    [[NSNotificationCenter defaultCenter] removeObserver:self name:UIKeyboardWillChangeFrameNotification object:nil];
    [self clearPlayer];
}

@end

@interface SenkoAppDelegate : UIResponder <UIApplicationDelegate>
@property (nonatomic, strong) UIWindow *window;
@end

@implementation SenkoAppDelegate

- (BOOL)application:(UIApplication *)application didFinishLaunchingWithOptions:(NSDictionary *)options {
    self.window = [[UIWindow alloc] initWithFrame:[[UIScreen mainScreen] bounds]];
    UINavigationController *navigation =
        [[UINavigationController alloc] initWithRootViewController:[[SenkoViewController alloc] init]];
    navigation.navigationBar.translucent = NO;
    navigation.navigationBar.tintColor = [UIColor colorWithRed:0.34 green:0.47 blue:0.64 alpha:1];
    [navigation.navigationBar setBackgroundImage:BarBackground(44,
        [UIColor colorWithRed:0.64 green:0.70 blue:0.78 alpha:1],
        [UIColor colorWithRed:0.54 green:0.62 blue:0.72 alpha:1],
        [UIColor colorWithRed:0.50 green:0.59 blue:0.70 alpha:1],
        [UIColor colorWithRed:0.40 green:0.50 blue:0.63 alpha:1])
                                    forBarMetrics:UIBarMetricsDefault];
    self.window.rootViewController = navigation;
    [self.window makeKeyAndVisible];
    return YES;
}

@end

int main(int argc, char *argv[]) {
    @autoreleasepool {
        return UIApplicationMain(argc, argv, nil, NSStringFromClass([SenkoAppDelegate class]));
    }
}

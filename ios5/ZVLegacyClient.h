#import <Foundation/Foundation.h>

typedef void (^ZVResult)(NSDictionary *result, NSError *error);
typedef void (^ZVPreviewResult)(NSURL *url, NSError *error);

// One guest session per client. Completion blocks run on the main queue.
@interface ZVLegacyClient : NSObject

- (id)initWithOperationsURL:(NSURL *)operationsURL error:(NSError **)error;
- (void)searchTracks:(NSString *)query limit:(NSUInteger)limit completion:(ZVResult)completion;
- (void)previewForTrack:(NSString *)trackID completion:(ZVPreviewResult)completion;
- (void)executeQuery:(NSString *)name variables:(NSDictionary *)variables completion:(ZVResult)completion;

@end

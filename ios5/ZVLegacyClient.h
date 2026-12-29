#import <Foundation/Foundation.h>

typedef void (^ZVResult)(NSDictionary *result, NSError *error);
typedef void (^ZVStreamResult)(NSArray *fullStreams, NSURL *preview, NSError *error);
typedef void (^ZVAccountResult)(BOOL hasToken, NSError *error);

// One session per client. Completion blocks run on the main queue.
@interface ZVLegacyClient : NSObject

- (id)initWithOperationsURL:(NSURL *)operationsURL error:(NSError **)error;
- (void)checkAccountWithCompletion:(ZVAccountResult)completion;
- (void)importToken:(NSString *)value completion:(ZVAccountResult)completion;
- (void)signOutWithCompletion:(ZVAccountResult)completion;
- (void)searchTracks:(NSString *)query limit:(NSUInteger)limit completion:(ZVResult)completion;
- (void)streamsForTrack:(NSString *)trackID completion:(ZVStreamResult)completion;
- (void)executeQuery:(NSString *)name variables:(NSDictionary *)variables completion:(ZVResult)completion;

@end

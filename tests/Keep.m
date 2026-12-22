// SPDX-License-Identifier: MIT
#include "../example/UIKit.h"
@interface NSUserDefaults : NSObject
+ (instancetype)standardUserDefaults;
- (void)setInteger:(long)n forKey:(NSString *)key;
- (long)integerForKey:(NSString *)key;
- (void)setObject:(id)obj forKey:(NSString *)key;
- (NSString *)stringForKey:(NSString *)key;
@end
@interface NSFileManager : NSObject
+ (instancetype)defaultManager;
- (_Bool)fileExistsAtPath:(NSString *)path;
@end
@interface NSString (Storage)
+ (instancetype)stringWithContentsOfFile:(NSString *)path encoding:(NSUInteger)encoding error:(void *)err;
- (_Bool)writeToFile:(NSString *)path atomically:(_Bool)atomic encoding:(NSUInteger)encoding error:(void *)err;
- (NSString *)stringByAppendingString:(NSString *)other;
@end
@interface UIApplication : NSObject
@property(readonly) long applicationState;
@property(readonly) id delegate;
@property(readonly) UIWindow *keyWindow;
@end
extern Class NSClassFromString(NSString *);
extern Class object_getClass(id);
extern const char *class_getName(Class);
extern SEL sel_registerName(const char *);
extern _Bool sel_isEqual(SEL,SEL);
extern int strcmp(const char *,const char *);
@interface Keep : NSObject {
    UIWindow *window;
    NSUserDefaults *prefs;
    UILabel *count, *file, *status;
    int total, phase;
}
@end
@implementation Keep
- (void)refresh {
    count.text=[@"Saved taps: " stringByAppendingString:[@(total) stringValue]];
    NSString *path=@"Documents/count.txt";
    NSString *saved=[[NSFileManager defaultManager] fileExistsAtPath:path] ?
        [NSString stringWithContentsOfFile:path encoding:4 error:0] : @"0";
    file.text=[@"File: " stringByAppendingString:saved];
}
- (void)add:(id)sender {
    total++;
    [prefs setInteger:total forKey:@"count"];
    if(![[@(total) stringValue] writeToFile:@"Documents/count.txt" atomically:1 encoding:4 error:0])
        status.text=@"Write failed";
    [self refresh];
}
- (signed char)application:(UIApplication *)app willFinishLaunchingWithOptions:(id)opts {
    phase=1;
    return app.delegate==self && app.applicationState==1;
}
- (signed char)application:(UIApplication *)app didFinishLaunchingWithOptions:(id)opts {
    if(phase!=1 || object_getClass(self)!=NSClassFromString(@"Keep") ||
       strcmp(class_getName(object_getClass(self)),"Keep") ||
       !sel_isEqual(@selector(add:),sel_registerName("add:"))) return 0;
    prefs=[NSUserDefaults standardUserDefaults];
    total=(int)[prefs integerForKey:@"count"];
    window=[UIWindow new];
    count=[UILabel new]; file=[UILabel new]; status=[UILabel new];
    [window addSubview:count]; [window addSubview:file]; [window addSubview:status];
    UILabel *last=[UILabel new];
    last.text=[prefs stringForKey:@"previous"] ?: @"First launch";
    [window addSubview:last];
    UIButton *button=[UIButton buttonWithType:1];
    [button setTitle:@"Save +1" forState:0];
    [button addTarget:self action:@selector(add:) forControlEvents:64];
    [window addSubview:button];
    [self refresh];
    [window makeKeyAndVisible];
    return app.keyWindow==window;
}
- (void)applicationDidBecomeActive:(UIApplication *)app {
    status.text=app.applicationState==0 && phase==4?@"Resumed":@"Active";
}
- (void)applicationWillResignActive:(UIApplication *)app {phase=2;}
- (void)applicationDidEnterBackground:(UIApplication *)app {
    if(phase==2 && app.applicationState==2){phase=3;status.text=@"Background";}
}
- (void)applicationWillEnterForeground:(UIApplication *)app {if(phase==3) phase=4;}
- (void)applicationWillTerminate:(UIApplication *)app {
    if(phase==3) [prefs setObject:@"Closed normally" forKey:@"previous"];
}
@end
int main(int argc,char **argv){
    @autoreleasepool {return UIApplicationMain(argc,argv,(id)0,NSStringFromClass([Keep class]));}
}

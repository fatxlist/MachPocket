// SPDX-License-Identifier: MIT
#include "../example/UIKit.h"
@interface NSObject (Runtime)
+ (instancetype)alloc;
- (instancetype)init;
- (_Bool)isKindOfClass:(Class)cls;
@end
@interface NSString (Text)
- (NSUInteger)length;
- (NSString *)substringFromIndex:(NSUInteger)n;
- (NSString *)substringToIndex:(NSUInteger)n;
- (_Bool)containsString:(NSString *)part;
- (NSString *)stringByAppendingString:(NSString *)part;
@end
@interface UIResponder : NSObject @end
@interface UIViewController (Loading)
- (void)viewDidLoad;
@end
@interface UITextField : UIView
@property(copy) NSString *text;
@property(copy) NSString *placeholder;
@end
@interface NSUserDefaults : NSObject
+ (instancetype)standardUserDefaults;
- (void)setObject:(id)obj forKey:(NSString *)key;
- (NSString *)stringForKey:(NSString *)key;
@end
@interface Editor : UIViewController {
    UITextField *input;
    UILabel *status;
}
@end
@implementation Editor
- (void)viewDidLoad {
    [super viewDidLoad];
    UILabel *title=[UILabel new];
    title.text=@"Memo";
    [self.view addSubview:title];
    input=[[UITextField alloc] init];
    input.placeholder=@"Type a note";
    input.text=[[NSUserDefaults standardUserDefaults] stringForKey:@"note"] ?: @"";
    [self.view addSubview:input];
    status=[UILabel new];
    status.text=[input.text length]?@"Restored":@"Ready";
    [self.view addSubview:status];
    UIButton *save=[UIButton buttonWithType:1];
    [save setTitle:@"Save" forState:0];
    [save addTarget:self action:@selector(save:) forControlEvents:64];
    [self.view addSubview:save];
    UIButton *clear=[UIButton buttonWithType:1];
    [clear setTitle:@"Clear" forState:0];
    [clear addTarget:self action:@selector(clear:) forControlEvents:64];
    [self.view addSubview:clear];
}
- (void)save:(id)sender {
    NSString *s=input.text;
    [[NSUserDefaults standardUserDefaults] setObject:s forKey:@"note"];
    NSString *prefix=[s containsString:@"!"]?@"Saved! ":@"Saved ";
    status.text=[prefix stringByAppendingString:[@((int)[s length]) stringValue]];
}
- (void)clear:(id)sender {
    input.text=@"";
    [self save:sender];
}
@end
@interface MemoDelegate : UIResponder { UIWindow *window; }
@end
@implementation MemoDelegate
- (signed char)application:(id)app didFinishLaunchingWithOptions:(id)opts {
    Editor *editor=[Editor new];
    if(![editor isKindOfClass:[UIViewController class]]) return 0;
    window=[UIWindow new];
    window.rootViewController=editor;
    [window makeKeyAndVisible];
    return 1;
}
@end
int main(int argc,char **argv){
    @autoreleasepool {return UIApplicationMain(argc,argv,(id)0,NSStringFromClass([MemoDelegate class]));}
}

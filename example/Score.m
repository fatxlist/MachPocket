// SPDX-License-Identifier: MIT
// Minimal API declarations. Clang emits the class metadata, selectors and ARC calls.
typedef unsigned long NSUInteger;
__attribute__((objc_root_class))
@interface NSObject { Class isa; }
+ (Class)class;
+ (instancetype)new;
@end
@interface NSString : NSObject @end
@interface NSNumber : NSObject
+ (NSNumber *)numberWithInt:(int)n;
- (NSString *)stringValue;
@end
@interface UIView : NSObject
- (void)addSubview:(UIView *)view;
@end
@interface UIViewController : NSObject
@property(readonly) UIView *view;
@end
@interface UIWindow : UIView
@property(strong) UIViewController *rootViewController;
- (void)makeKeyAndVisible;
@end
@interface UILabel : UIView
@property(copy) NSString *text;
@end
@interface UIButton : UIView
+ (instancetype)buttonWithType:(NSUInteger)type;
- (void)setTitle:(NSString *)title forState:(NSUInteger)state;
- (void)addTarget:(id)obj action:(SEL)action forControlEvents:(NSUInteger)mask;
@property(getter=isEnabled) _Bool enabled;
@end
extern NSString *NSStringFromClass(Class cls);
extern int UIApplicationMain(int,char **,NSString *,NSString *);
extern int increase(int);
extern int decrease(int);

@interface Score : NSObject { int points; }
- (void)change:(int)direction;
- (int)total;
@end
@implementation Score
- (void)change:(int)direction {
    points=direction>0?increase(points):direction<0?decrease(points):0;
}
- (int)total { return points; }
@end

@interface AppDelegate : NSObject {
    UIWindow *window;
    Score *model;
    UILabel *value;
    UIButton *minus;
}
@end
@implementation AppDelegate
- (void)refresh {
    int points=[model total];
    value.text=[@(points) stringValue];
    minus.enabled=points>0;
}
- (void)add:(id)sender { [model change:1]; [self refresh]; }
- (void)subtract:(id)sender { [model change:-1]; [self refresh]; }
- (void)clear:(id)sender { [model change:0]; [self refresh]; }
- (UIButton *)button:(NSString *)text action:(SEL)action {
    UIButton *button=[UIButton buttonWithType:1];
    [button setTitle:text forState:0];
    [button addTarget:self action:action forControlEvents:64];
    [window.rootViewController.view addSubview:button];
    return button;
}
- (signed char)application:(id)application didFinishLaunchingWithOptions:(id)options {
    model=[Score new];
    window=[UIWindow new];
    window.rootViewController=[UIViewController new];
    UILabel *title=[UILabel new];
    title.text=@"Счёт";
    [window.rootViewController.view addSubview:title];
    value=[UILabel new];
    [window.rootViewController.view addSubview:value];
    [self button:@"+ 1" action:@selector(add:)];
    minus=[self button:@"− 1" action:@selector(subtract:)];
    [self button:@"Обнулить" action:@selector(clear:)];
    [self refresh];
    [window makeKeyAndVisible];
    return 1;
}
@end
int main(int argc,char **argv) {
    @autoreleasepool {
        return UIApplicationMain(argc,argv,(id)0,NSStringFromClass([AppDelegate class]));
    }
}

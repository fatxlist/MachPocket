// SPDX-License-Identifier: MIT
#include "UIKit.h"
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
    title.text=@"Score";
    [window.rootViewController.view addSubview:title];
    value=[UILabel new];
    [window.rootViewController.view addSubview:value];
    [self button:@"+ 1" action:@selector(add:)];
    minus=[self button:@"− 1" action:@selector(subtract:)];
    [self button:@"Reset" action:@selector(clear:)];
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

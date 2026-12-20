// SPDX-License-Identifier: MIT
// Minimal declarations for the subset used here. Compile with the iOS Objective-C ABI.
typedef unsigned long NSUInteger;
typedef void (*IMP)(id,SEL,id);
extern Class objc_allocateClassPair(Class,const char *,NSUInteger);
extern void objc_registerClassPair(Class);
extern signed char class_addMethod(Class,SEL,IMP,const char *);
@interface NSObject
+ (Class)class;
+ (id)new;
@end
@interface NSString : NSObject
+ (id)stringWithUTF8String:(const char *)s;
- (NSUInteger)length;
@end
@interface NSArray : NSObject
+ (id)arrayWithObjects:(id const *)items count:(NSUInteger)n;
- (id)objectAtIndex:(NSUInteger)index;
- (NSUInteger)count;
@end
@interface NSDictionary : NSObject
+ (id)dictionaryWithObject:(id)value forKey:(id)key;
- (id)objectForKey:(id)key;
@end
@interface UIView : NSObject
- (void)addSubview:(UIView *)view;
@end
@interface UIViewController : NSObject
- (UIView*)view;
@end
@interface UIWindow : UIView
- (void)setRootViewController:(UIViewController*)controller;
- (void)makeKeyAndVisible;
@end
@interface UILabel : UIView
- (void)setText:(NSString *)text;
@end
@interface UIImage : NSObject
+ (id)systemImageNamed:(NSString *)name;
@end
@interface UIImageView : UIView
- (void)setImage:(UIImage *)image;
@end
@interface UIButton : UIView
- (void)setTitle:(NSString *)title forState:(NSUInteger)state;
- (void)addTarget:(id)target action:(SEL)action forControlEvents:(NSUInteger)events;
@end

static UILabel *label;
static UIImageView *icon;
static NSArray *icons;
static unsigned taps;
static NSString *str(const char *s) { return [NSString stringWithUTF8String:s]; }

static void refresh(void) {
    char text[32]="Pulse   /   000";
    for (unsigned n=taps,i=15;i>12;n/=10) text[--i]='0'+n%10;
    [label setText:str(text)];
    [icon setImage:[icons objectAtIndex:taps%[icons count]]];
}
static void advance(id self,SEL cmd,id sender) {
    taps=(taps+1)%1000;
    refresh();
}
static void reset(id self,SEL cmd,id sender) {
    taps=0;
    refresh();
}
static signed char launch(id self,SEL cmd,id app,id options) {
    UIViewController *controller=[UIViewController new];
    Class counter=objc_allocateClassPair([NSObject class],"Counter",0);
    class_addMethod(counter,@selector(advance:),advance,"v@:@");
    class_addMethod(counter,@selector(reset:),reset,"v@:@");
    objc_registerClassPair(counter);
    id owner=[counter new];
    UIWindow *window=[UIWindow new];
    [window setRootViewController:controller];
    icon=[UIImageView new];
    label=[UILabel new];
    id symbols[] = {[UIImage systemImageNamed:str("heart.fill")],
                    [UIImage systemImageNamed:str("star.fill")],
                    [UIImage systemImageNamed:str("bolt.fill")]};
    icons=[NSArray arrayWithObjects:symbols count:3];
    NSDictionary *names=[NSDictionary dictionaryWithObject:str("Ещё один") forKey:str("next")];
    NSString *title=[names objectForKey:str("next")];
    if ([title length]!=8 || [icons count]!=3) return 0;
    UIButton *plus=[UIButton new], *zero=[UIButton new];
    [plus setTitle:title forState:0];
    [plus addTarget:owner action:@selector(advance:) forControlEvents:64];
    [zero setTitle:str("Сбросить") forState:0];
    [zero addTarget:owner action:@selector(reset:) forControlEvents:64];
    refresh();
    [[controller view] addSubview:icon];
    [[controller view] addSubview:label];
    [[controller view] addSubview:plus];
    [[controller view] addSubview:zero];
    [window makeKeyAndVisible];
    return 1;
}
extern int UIApplicationMain(int,char **,NSString *,NSString *);
int main(int argc,char **argv){
    Class cls=objc_allocateClassPair([NSObject class],"AppDelegate",0);
    class_addMethod(cls,@selector(application:didFinishLaunchingWithOptions:),(IMP)launch,"c@:@@");
    objc_registerClassPair(cls);
    return UIApplicationMain(argc,argv,(id)0,@"AppDelegate");
}

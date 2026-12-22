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

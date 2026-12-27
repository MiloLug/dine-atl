/* SPDX-License-Identifier: MIT */
#import <QuartzCore/QuartzCore.h>
#import <UIKit/UIKit.h>

#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>

#include "src/shared/alert.h"
#include "src/shared/input.h"
#include "src/shared/upcall.h"
#include "src/shared/watchdog.h"
#include "src/shared/windows.h"
#include "src/slots/gfx.h"
#include "src/slots/loop.h"
#include "src/slots/ui.h"

#include "../../gfx/coregraphics/coregraphics.h"
#include "../records/records.h"
#import "dialog.h"
#import "input.h"
#import "panel.h"
#import "queue.h"
#import "surface.h"
#import "toast.h"

/* A UIView per view record, an ATLLabel per text record (an ATLButton per button's, a UITextField or
 * UITextView per edit record's), in the surface the host gave; the shown activity's frame goes to
 * the surface as ATLSurface. Changes queue on any Android thread and reach UIKit's thread in
 * order, one batch per layout or draw pass. Text measurement waits for UIKit's thread:
 * deadlock-free only while main never waits for the Android thread. */

// each node view hands the touches UIKit gives it to input.m
#define FORWARD_TOUCHES                                                            \
	-(BOOL)atlForwardsTouches                                                      \
	{                                                                              \
		return YES;                                                                \
	}                                                                              \
	-(void)touchesBegan : (NSSet<UITouch *> *)touches withEvent : (UIEvent *)event \
	{                                                                              \
		input_touches(touches, event, UITouchPhaseBegan);                          \
	}                                                                              \
	-(void)touchesMoved : (NSSet<UITouch *> *)touches withEvent : (UIEvent *)event \
	{                                                                              \
		input_touches(touches, event, UITouchPhaseMoved);                          \
	}                                                                              \
	-(void)touchesEnded : (NSSet<UITouch *> *)touches withEvent : (UIEvent *)event \
	{                                                                              \
		input_touches(touches, event, UITouchPhaseEnded);                          \
	}                                                                              \
	-(void)touchesCancelled : (NSSet<UITouch *> *)touches withEvent : (UIEvent *)event \
	{                                                                              \
		input_touches(touches, event, UITouchPhaseCancelled);                      \
	}

// a root (an activity's or a window's over them) is the first responder while it has the keys:
// the hardware keyboard's presses
@interface ATLView : UIView
@property(nonatomic) BOOL atlRoot;
@end

// touches on none of its subviews go through
@interface ATLPassView : UIView
@end

/* The windows over the activities (ui_window_set_roots): the surface's top subview, holding an
 * ATLWindowContainer per window, the topmost last. */
@interface ATLOverlayContainer : ATLPassView
@property(nonatomic, weak) UIView *keyRoot; // the root that last took the keys
@end

// a window over the activities: its dim and an alert's panel under its root, all at the surface's
// coordinates
@interface ATLWindowContainer : ATLPassView
@property(nonatomic) UIView *dim;
@property(nonatomic) UIView *panel;
@end

// a window's dim, or a clear one under a touch-modal window: a touch on it is the window's
// outside touch (records picks the window)
@interface ATLDimView : UIView
@end

/* On the surface: a DOWN on a native control (a field, a scroll view), which records never sees,
 * still gives the windows that watch outside touches their ACTION_OUTSIDE. It never recognizes. */
@interface ATLOutsideWatch : UIGestureRecognizer
@end

static void root_take_responder(UIView *root);

// an edit view's report waiting for the Android thread; freed there, after the record
struct edit_report_box {
	struct ui_view *view;
	bool posted;
	char *prev, *text; // the waiting report's
	int prev_start, prev_end, start, end;
	uint32_t seq;
};

@interface ATLEditState : NSObject
@property(nonatomic) struct ui_view *record; // NULL once freed
@property(nonatomic) struct edit_report_box *box;
@property(nonatomic, copy) NSString *prev; // the last reported or applied state
@property(nonatomic) NSInteger prevStart, prevEnd;
@property(nonatomic) uint32_t seq;
@property(nonatomic) bool applying;    // a snapshot's changes don't report
@property(nonatomic) bool wasMarked;   // the next committed state reports, changed or not
@property(nonatomic) bool multiline;
@property(nonatomic) bool tapFocus;    // ui_edit_config's tap_focus, tap_keyboard and editable
@property(nonatomic) bool tapKeyboard;
@property(nonatomic) bool editable;
@property(nonatomic) bool javaKeyboard; // Java showed the keyboard of a field whose tap shows none, until it ends editing
@property(nonatomic) bool pad;          // a number or phone pad: the return button floats above it
@property(nonatomic) enum ui_return_key returnKey;
@property(nonatomic, copy) NSString *hint;
@property(nonatomic) UIEdgeInsets padding;
@end

@interface ATLEditField : UITextField
@property(nonatomic) ATLEditState *atlState;
@end
// UIKit's thread: the field the keyboard types into, as Java asked or the user tapped
static UIView *keyboard_field;

// UIKit's thread: a first-responder change Java commands is not the user's: no focus upcall, and a
// field takes it whatever its tap would do. UIKit calls the begin and end delegates inside the change.
static bool java_moves_responder;

static void java_moves(void (^change)(void))
{
	bool was = java_moves_responder;
	java_moves_responder = true;
	change();
	java_moves_responder = was;
}

// the app of the thread that made the view, NULL for a thread of no app
static struct atl_app *view_app(struct ui_view *view)
{
	return view->window ? view->window->app : NULL;
}

static struct loop_main *view_loop(struct ui_view *view)
{
	struct atl_app *app = view_app(view);
	return app ? atl_app_loop(app) : NULL;
}
static void edit_box_free(struct edit_report_box *box);

// UIKit's hit test less its alpha rule: Android's dispatch ignores alpha
static UIView *hit_any_alpha(UIView *view, CGPoint point, UIEvent *event)
{
	if (view.hidden || !view.userInteractionEnabled || ![view pointInside:point withEvent:event])
		return nil;
	for (UIView *child in view.subviews.reverseObjectEnumerator) {
		UIView *hit = [child hitTest:[child convertPoint:point fromView:view] withEvent:event];
		if (hit)
			return hit;
	}
	return view;
}

@implementation ATLView
FORWARD_TOUCHES

- (UIView *)hitTest:(CGPoint)point withEvent:(UIEvent *)event
{
	return hit_any_alpha(self, point, event);
}

- (BOOL)canBecomeFirstResponder
{
	return _atlRoot;
}

// an activity's root shown before Dine put the surface in a window; a window's root takes the keys
// in records_roots_changed
- (void)didMoveToWindow
{
	[super didMoveToWindow];
	if (_atlRoot && !self.hidden && self.window && ![self.superview isKindOfClass:ATLWindowContainer.class])
		root_take_responder(self);
}

- (void)pressesBegan:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event
{
	input_presses(self, presses, INPUT_PRESS_DOWN);
}

- (void)pressesEnded:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event
{
	input_presses(self, presses, INPUT_PRESS_UP);
}

- (void)pressesCancelled:(NSSet<UIPress *> *)presses withEvent:(UIPressesEvent *)event
{
	input_presses(self, presses, INPUT_PRESS_CANCEL);
}
@end

@implementation ATLPassView
- (UIView *)hitTest:(CGPoint)point withEvent:(UIEvent *)event
{
	UIView *hit = [super hitTest:point withEvent:event];
	return hit == self ? nil : hit;
}
@end

@implementation ATLOverlayContainer
@end

@implementation ATLWindowContainer
@end

@implementation ATLOutsideWatch
- (instancetype)init
{
	self = [super initWithTarget:nil action:nil];
	self.cancelsTouchesInView = NO;
	self.delaysTouchesBegan = NO;
	self.delaysTouchesEnded = NO;
	return self;
}

- (void)touchesBegan:(NSSet<UITouch *> *)touches withEvent:(UIEvent *)event
{
	for (UITouch *touch in touches) {
		if (![touch.view respondsToSelector:@selector(atlForwardsTouches)])
			input_native_down(self.view, [touch locationInView:self.view]);
	}
	self.state = UIGestureRecognizerStateFailed;
}
@end

@implementation ATLDimView
FORWARD_TOUCHES

- (BOOL)isAccessibilityElement
{
	return YES;
}

- (NSString *)accessibilityLabel
{
	return @"Dismiss";
}

- (UIAccessibilityTraits)accessibilityTraits
{
	return UIAccessibilityTraitButton;
}

// a tap in the dim's corner, outside the window: Java decides whether it closes (shouldCloseOnTouch)
- (BOOL)accessibilityActivate
{
	input_tap(self, CGPointMake(1, 1));
	return YES;
}
@end

// a text record's view, ATLLabel or ATLButton; runs: the record's struct ui_text_run array, nil for none
@protocol ATLText
- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment;
- (void)atlSetColor:(UIColor *)color;
- (void)atlSetPadding:(UIEdgeInsets)padding;
@optional
// TextView's max lines, 0: none; the lines past it don't show, without an ellipsis (Android's clip)
// unless the view ellipsizes
- (void)atlSetMaxLines:(int)max ellipsize:(enum ui_ellipsize)ellipsize;
@end

// an edit record's view
@protocol ATLEditor <ATLText, UITextInput>
@property(nonatomic) ATLEditState *atlState; // moves to the view that replaces this one
@end

static CGFloat scale(void);
static NSAttributedString *styled(NSString *text, NSData *runs, UIFont *base_font, UIColor *base_color, NSTextAlignment alignment);
static NSMutableAttributedString *styled_runs(NSString *text, NSData *runs, UIFont *base_font, UIColor *base_color);

/* a node's display list (background, onDraw) under its subviews, drawn asynchronously by CA. The
 * layer covers the part of the list the view shows: framed at the view's bounds' origin (the scroll
 * offset, in the view's content space), with the list drawn back from there. */
@interface ATLDrawLayer : CALayer
@property(nonatomic) struct gfx_canvas *list; // a ref of its own
@property(nonatomic) CGPoint origin;          // pt
@end

@implementation ATLDrawLayer
+ (id<CAAction>)defaultActionForKey:(NSString *)event
{
	return (id<CAAction>)[NSNull null];
}

- (void)setList:(struct gfx_canvas *)list
{
	if (list)
		cg_list_ref(list);
	if (_list)
		gfx_canvas_free(_list);
	_list = list;
}

- (void)dealloc
{
	if (_list)
		gfx_canvas_free(_list);
}

- (void)drawInContext:(CGContextRef)context
{
	if (!_list)
		return;
	CGContextTranslateCTM(context, -_origin.x, -_origin.y);
	cg_list_draw(_list, context, self.contentsScale);
}
@end

// a label's text is its own layer's contents, which every sublayer covers: it draws its list itself
@interface ATLLabel : UILabel <ATLText>
@property(nonatomic) UIEdgeInsets padding;
@property(nonatomic) struct gfx_canvas *list; // a ref of its own
@end

// the font, color and alignment Java set, kept: attributedText rewrites UILabel's from its first character
@implementation ATLLabel {
	NSData *_runs;
	UIFont *_atlFont;
	UIColor *_atlColor;
	NSTextAlignment _atlAlignment;
	NSLineBreakMode _atlBreak;
	bool _atlBreakSet;
}
FORWARD_TOUCHES

// a tap at its middle, as VoiceOver taps an element that declines: a list's row takes it
- (BOOL)accessibilityActivate
{
	input_tap(self, CGPointMake(CGRectGetMidX(self.bounds), CGRectGetMidY(self.bounds)));
	return YES;
}

- (void)setList:(struct gfx_canvas *)list
{
	if (list)
		cg_list_ref(list);
	if (_list)
		gfx_canvas_free(_list);
	_list = list;
	[self setNeedsDisplay];
}

- (void)dealloc
{
	if (_list)
		gfx_canvas_free(_list);
}

- (void)drawRect:(CGRect)rect
{
	if (_list)
		cg_list_draw(_list, UIGraphicsGetCurrentContext(), scale());
	[super drawRect:rect];
}

// a styled text is set whole again on a color change: textColor would recolor every run
- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment
{
	_runs = runs;
	_atlFont = font;
	_atlAlignment = alignment;
	if (runs) {
		self.attributedText = styled(text, runs, font, _atlColor ?: UIColor.labelColor, alignment);
		[self atlKeepBreak];
		return;
	}
	self.text = text;
	self.font = font;
	self.textAlignment = alignment;
	self.textColor = _atlColor ?: UIColor.labelColor;
}

// an attributed text brings a paragraph style with its own line break mode
- (void)atlKeepBreak
{
	if (_atlBreakSet)
		self.lineBreakMode = _atlBreak;
}

- (void)atlSetColor:(UIColor *)color
{
	_atlColor = color;
	if (_runs) {
		self.attributedText = styled(self.text, _runs, _atlFont, color, _atlAlignment);
		[self atlKeepBreak];
	} else {
		self.textColor = color;
	}
}

- (void)atlSetPadding:(UIEdgeInsets)padding
{
	self.padding = padding;
	[self setNeedsDisplay];
}

- (void)atlSetMaxLines:(int)max ellipsize:(enum ui_ellipsize)ellipsize
{
	self.numberOfLines = max;
	_atlBreak = !max || ellipsize == UI_ELLIPSIZE_END ? NSLineBreakByTruncatingTail
	    : ellipsize == UI_ELLIPSIZE_START               ? NSLineBreakByTruncatingHead
	    : ellipsize == UI_ELLIPSIZE_MIDDLE              ? NSLineBreakByTruncatingMiddle
	                                                    : NSLineBreakByWordWrapping;
	_atlBreakSet = true;
	self.lineBreakMode = _atlBreak;
}

// at the top left of the padded bounds, TextView's default gravity; UILabel centers vertically
- (void)drawTextInRect:(CGRect)rect
{
	CGRect inner = UIEdgeInsetsInsetRect(rect, self.padding);
	CGRect text = [self textRectForBounds:inner limitedToNumberOfLines:self.numberOfLines];
	text.origin = inner.origin;
	text.size.width = inner.size.width;
	[super drawTextInRect:text];
}
@end

// a progress record's view: a bar, or a spinner while indeterminate
@interface ATLProgress : UIView
- (void)atlSetFraction:(float)fraction indeterminate:(bool)indeterminate;
@end

@implementation ATLProgress {
	UIProgressView *_bar;
	UIActivityIndicatorView *_spinner; // hides itself while it's still
}
FORWARD_TOUCHES

- (instancetype)initWithFrame:(CGRect)frame
{
	if ((self = [super initWithFrame:frame])) {
		_bar = [[UIProgressView alloc] initWithProgressViewStyle:UIProgressViewStyleDefault];
		_spinner = [[UIActivityIndicatorView alloc] initWithActivityIndicatorStyle:UIActivityIndicatorViewStyleMedium];
		for (UIView *part in @[_bar, _spinner]) {
			part.userInteractionEnabled = NO;
			[self addSubview:part];
		}
	}
	return self;
}

- (void)atlSetFraction:(float)fraction indeterminate:(bool)indeterminate
{
	_bar.progress = fraction;
	_bar.hidden = indeterminate;
	if (indeterminate)
		[_spinner startAnimating];
	else
		[_spinner stopAnimating];
}

- (void)layoutSubviews
{
	[super layoutSubviews];
	CGSize size = self.bounds.size;
	CGFloat height = [_bar sizeThatFits:size].height;
	_bar.frame = CGRectMake(0, (size.height - height) / 2, size.width, height);
	_spinner.center = CGPointMake(size.width / 2, size.height / 2);
}
@end

static void click_post(void *data)
{
	struct ui_view *view = data;
	if (view->ref) // its last free waits behind this post
		atl_upcall_click(view->ref);
}

static UIImage *box_image(enum ui_button kind, bool checked)
{
	NSString *name = kind == UI_BUTTON_CHECK ? (checked ? @"checkmark.square.fill" : @"square")
	                                         : (checked ? @"largecircle.fill.circle" : @"circle");
	UIImage *image = [UIImage systemImageNamed:name];
	if (!image) {
		printf("atl: no SF Symbol %s\n", name.UTF8String);
		fflush(stdout);
	}
	return image;
}

#define SWITCH_SPACING 8 // pt between a switch's text and its UISwitch

/* A button record's view: a UIButton, or a label and a UISwitch, showing Java's state only; the touches
 * go to input.m as any view's. Accessibility activation (VoiceOver, uidrive's `activate`) is a click,
 * as TalkBack's is. */
@interface ATLButton : UIView <ATLText>
@property(nonatomic) bool enabled;
@property(nonatomic) bool hasBackground; // push and toggle: plain instead of gray
- (instancetype)initWithRecord:(struct ui_view *)view kind:(enum ui_button)kind;
- (void)atlSetPressed:(bool)pressed checked:(bool)checked;
- (void)detachRecord;
- (CGSize)contentSizeThatFits:(CGFloat)width; // pt, without padding
@end

@implementation ATLButton {
	struct ui_view *_record; // NULL for a scratch view, or once freed
	enum ui_button _kind;
	UIButton *_button; // all but a switch
	UILabel *_label;   // a switch's text
	UISwitch *_toggle;
	NSString *_text;
	NSData *_runs;
	UIFont *_font;
	UIColor *_color;
	UIEdgeInsets _padding;
	bool _pressed, _checked;
}
FORWARD_TOUCHES

- (instancetype)initWithRecord:(struct ui_view *)view kind:(enum ui_button)kind
{
	if ((self = [super initWithFrame:CGRectZero])) {
		_record = view;
		_kind = kind;
		_text = @"";
		_enabled = true;
		if (kind == UI_BUTTON_SWITCH) {
			_label = [UILabel new];
			_label.numberOfLines = 0;
			_toggle = [UISwitch new];
			_toggle.userInteractionEnabled = NO;
			[self addSubview:_label];
			[self addSubview:_toggle];
		} else {
			_button = [UIButton buttonWithConfiguration:[UIButtonConfiguration plainButtonConfiguration] primaryAction:nil];
			_button.userInteractionEnabled = NO;
			[self addSubview:_button];
		}
		self.isAccessibilityElement = YES;
		[self update];
	}
	return self;
}

- (void)update
{
	UIColor *color = _enabled ? _color : nil; // nil: the control's own, dimmed when disabled
	if (_toggle) {
		_label.font = _font;
		_label.textColor = color ?: UIColor.labelColor;
		if (_runs)
			_label.attributedText = styled(_text, _runs, _font, color ?: UIColor.labelColor, NSTextAlignmentNatural);
		else
			_label.text = _text;
		[_toggle setOn:_checked animated:YES];
		_toggle.enabled = _enabled;
	} else {
		bool box = _kind == UI_BUTTON_CHECK || _kind == UI_BUTTON_RADIO;
		UIButtonConfiguration *config;
		if (box || _hasBackground)
			config = [UIButtonConfiguration plainButtonConfiguration];
		else if (_kind == UI_BUTTON_TOGGLE && _checked)
			config = [UIButtonConfiguration filledButtonConfiguration];
		else
			config = [UIButtonConfiguration grayButtonConfiguration];
		// the title's lines align by titleAlignment, which a paragraph style would override
		config.attributedTitle = styled_runs(_text, _runs, _font, color);
		config.titleAlignment = box ? UIButtonConfigurationTitleAlignmentLeading : UIButtonConfigurationTitleAlignmentCenter;
		// a background and Android padding: the view's frame already insets by it. Without padding
		// (ATL's Button takes no theme padding) UIKit's insets stay
		if (_hasBackground && !UIEdgeInsetsEqualToEdgeInsets(_padding, UIEdgeInsetsZero))
			config.contentInsets = NSDirectionalEdgeInsetsZero;
		if (box) {
			config.image = box_image(_kind, _checked);
			config.imagePadding = 8;
			config.imagePlacement = NSDirectionalRectEdgeLeading;
			config.contentInsets = NSDirectionalEdgeInsetsZero;
			if (_font)
				config.preferredSymbolConfigurationForImage = [UIImageSymbolConfiguration configurationWithFont:_font];
		}
		_button.configuration = config;
		_button.contentHorizontalAlignment = box ? UIControlContentHorizontalAlignmentLeading : UIControlContentHorizontalAlignmentCenter;
		_button.highlighted = _pressed;
		_button.selected = _kind == UI_BUTTON_TOGGLE && _checked;
		_button.enabled = _enabled;
	}
	self.accessibilityLabel = _text;
	UIAccessibilityTraits traits = UIAccessibilityTraitButton;
	if (_checked && _kind != UI_BUTTON_PUSH && _kind != UI_BUTTON_SWITCH)
		traits |= UIAccessibilityTraitSelected;
	if (!_enabled)
		traits |= UIAccessibilityTraitNotEnabled;
	self.accessibilityTraits = traits;
	self.accessibilityValue = _kind == UI_BUTTON_SWITCH ? (_checked ? @"1" : @"0") : nil;
}

- (void)layoutSubviews
{
	[super layoutSubviews];
	CGRect inner = UIEdgeInsetsInsetRect(self.bounds, _padding);
	if (_toggle) {
		// its drawn size: intrinsicContentSize leaves out an alignment inset
		CGSize size = [_toggle sizeThatFits:CGSizeZero];
		_toggle.frame = CGRectMake(CGRectGetMaxX(inner) - size.width, CGRectGetMidY(inner) - size.height / 2, size.width, size.height);
		_label.frame = CGRectMake(inner.origin.x, inner.origin.y, MAX(0, inner.size.width - size.width - SWITCH_SPACING), inner.size.height);
	} else {
		_button.frame = inner;
	}
}

- (CGSize)contentSizeThatFits:(CGFloat)width
{
	if (_toggle) {
		CGSize toggle = [_toggle sizeThatFits:CGSizeZero];
		CGSize label = [_label sizeThatFits:CGSizeMake(MAX(0, width - toggle.width - SWITCH_SPACING), CGFLOAT_MAX)];
		if (!_text.length)
			label.height = _label.font.lineHeight;
		return CGSizeMake(label.width + SWITCH_SPACING + toggle.width, MAX(label.height, toggle.height));
	}
	return [_button sizeThatFits:CGSizeMake(width, CGFLOAT_MAX)];
}

- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment
{
	_text = text;
	_runs = runs;
	_font = font;
	[self update];
	[self setNeedsLayout];
}

- (void)atlSetColor:(UIColor *)color
{
	_color = color;
	[self update];
}

- (void)atlSetPadding:(UIEdgeInsets)padding
{
	bool padded = !UIEdgeInsetsEqualToEdgeInsets(padding, UIEdgeInsetsZero);
	bool was = !UIEdgeInsetsEqualToEdgeInsets(_padding, UIEdgeInsetsZero);
	_padding = padding;
	if (padded != was)
		[self update];
	[self setNeedsLayout];
}

- (void)atlSetPressed:(bool)pressed checked:(bool)checked
{
	_pressed = pressed;
	_checked = checked;
	[self update];
}

- (void)setEnabled:(bool)enabled
{
	_enabled = enabled;
	[self update];
}

- (void)setHasBackground:(bool)hasBackground
{
	_hasBackground = hasBackground;
	[self update];
}

- (void)detachRecord
{
	_record = NULL;
}

- (BOOL)accessibilityActivate
{
	if (!_enabled || !_record)
		return NO;
	atl_input_post(view_app(_record), click_post, _record);
	return YES;
}
@end

// the offset UIKit reached, for the Android thread
struct scroll_report {
	struct ui_view *view;
	int x, y; // px
	bool posted;
};

static pthread_mutex_t report_lock = PTHREAD_MUTEX_INITIALIZER;

// a record's ref is NULL from ui_view_free; its last free waits behind the reports in the queue
static void deliver_report(void *data)
{
	struct scroll_report *report = data;
	pthread_mutex_lock(&report_lock);
	int x = report->x, y = report->y;
	report->posted = false;
	pthread_mutex_unlock(&report_lock);
	struct ui_view *view = report->view;
	if (!view->ref)
		return;
	view->scroll_x = x;
	view->scroll_y = y;
	atl_upcall_scrolled(view->ref, x, y);
}

static void reframe_draw_layer(UIView *view);

/* the toolkit's offset is the truth: each one UIKit reaches goes to Java, the newest while one waits.
 * The user's bounce past an end stays UIKit's (AOSP overflings 6 dp at most); Java's own requests go
 * back unclamped, since a scrollTo made in a layout pass reaches UIKit before its contentSize. */
@interface ATLScrollView : UIScrollView <UIScrollViewDelegate>
@property(nonatomic, readonly) struct scroll_report *report;
@end

@implementation ATLScrollView
FORWARD_TOUCHES

- (UIView *)hitTest:(CGPoint)point withEvent:(UIEvent *)event
{
	return hit_any_alpha(self, point, event);
}

- (instancetype)initWithRecord:(struct ui_view *)view horizontal:(bool)horizontal
{
	if ((self = [super initWithFrame:CGRectZero])) {
		_report = calloc(1, sizeof(*_report));
		_report->view = view;
		self.delegate = self;
		self.contentInsetAdjustmentBehavior = UIScrollViewContentInsetAdjustmentNever; // the safe area is the host's
		self.multipleTouchEnabled = YES;
		self.showsHorizontalScrollIndicator = horizontal;
		self.showsVerticalScrollIndicator = !horizontal;
		// a vertical node doesn't pan while its content fits, as Android's ScrollView takes no drag then;
		// a horizontal one does, as HorizontalScrollView
		self.alwaysBounceHorizontal = horizontal;
		self.alwaysBounceVertical = NO;
	}
	return self;
}

- (void)scrollViewDidScroll:(UIScrollView *)scrollView
{
	CGFloat s = atl_screen_get()->density_dpi / 160.;
	CGPoint offset = self.contentOffset;
	if (self.isDragging || self.isDecelerating) {
		CGSize size = self.bounds.size;
		CGSize content = self.contentSize;
		offset.x = MAX(0, MIN(offset.x, content.width - size.width));
		offset.y = MAX(0, MIN(offset.y, content.height - size.height));
	}
	reframe_draw_layer(self);
	pthread_mutex_lock(&report_lock);
	_report->x = lround(offset.x * s);
	_report->y = lround(offset.y * s);
	bool post = !_report->posted;
	_report->posted = true;
	pthread_mutex_unlock(&report_lock);
	if (post && !atl_input_post(view_app(_report->view), deliver_report, _report)) {
		pthread_mutex_lock(&report_lock);
		_report->posted = false;
		pthread_mutex_unlock(&report_lock);
	}
}
@end

/* An app's queue to UIKit and its windows (struct atl_app's ui): made with its first window, kept
 * for the process's life. Each app's main thread flushes its own batches. */
struct uikit_app {
	struct atl_app *app;
	struct ui_window **windows; // these and their surfaces: under apps_lock
	size_t n_windows;
	pthread_mutex_t pending_lock; // pending, flush_posted and closed
	void *pending;                // NSMutableArray<dispatch_block_t>, retained; NULL when empty
	bool flush_posted;
	bool closed; // its windows are gone: nothing flushes any more, an op goes to UIKit's thread at once
	atomic_int batches_in_flight; // flushed, not yet run on UIKit's thread
	atomic_bool draw_wanted;      // a draw pass waits for the next frame
	void *input;                  // input.m's state of the app, retained
};

// every app's, for the frame link and for input on UIKit's thread; a loop's own lock is taken under it
static pthread_mutex_t apps_lock = PTHREAD_MUTEX_INITIALIZER;
static struct uikit_app **apps;
static size_t n_apps;

// the surface's points: hosts pass density 160 × screen scale
static CGFloat scale(void)
{
	return atl_screen_get()->density_dpi / 160.;
}

// UIKit's thread only
static UIView *native(struct ui_view *view)
{
	return (__bridge UIView *)view->native;
}

static UIColor *color(uint32_t argb)
{
	return [UIColor colorWithRed:((argb >> 16) & 0xFF) / 255. green:((argb >> 8) & 0xFF) / 255. blue:(argb & 0xFF) / 255. alpha:(argb >> 24) / 255.];
}

// gfx's font, so Paint measures as the labels do; UI_TEXT_BOLD and _ITALIC are GFX_FONT_'s
static UIFont *font(float size, int style)
{
	return (__bridge_transfer UIFont *)cg_font(size / scale(), GFX_FONT_SANS, style);
}

// the record's runs for UIKit's thread, nil for none
static NSData *runs_data(const struct ui_view *view)
{
	return view->n_runs ? [NSData dataWithBytes:view->runs length:view->n_runs * sizeof(*view->runs)] : nil;
}

// text in font and color, each run's styles over its range; the runs' indices are UTF-16, as NSString's
static NSMutableAttributedString *styled_runs(NSString *text, NSData *runs, UIFont *base_font, UIColor *base_color)
{
	NSMutableDictionary *base = [NSMutableDictionary dictionary];
	if (base_font)
		base[NSFontAttributeName] = base_font;
	if (base_color)
		base[NSForegroundColorAttributeName] = base_color;
	NSMutableAttributedString *out = [[NSMutableAttributedString alloc] initWithString:text ?: @"" attributes:base];
	UIFont *run_base = base_font ?: [UIFont systemFontOfSize:UIFont.labelFontSize];
	UIFontDescriptorSymbolicTraits traits = run_base.fontDescriptor.symbolicTraits;
	int base_style = (traits & UIFontDescriptorTraitBold ? UI_TEXT_BOLD : 0) | (traits & UIFontDescriptorTraitItalic ? UI_TEXT_ITALIC : 0);
	const struct ui_text_run *run = runs.bytes;
	for (size_t i = 0; i < runs.length / sizeof(*run); i++, run++) {
		NSRange range = NSIntersectionRange(NSMakeRange(run->start, MAX(run->end - run->start, 0)), NSMakeRange(0, out.length));
		if (!range.length)
			continue;
		if (run->set & (UI_RUN_SIZE | UI_RUN_STYLE | UI_RUN_FAMILY)) {
			CGFloat size = run->set & UI_RUN_SIZE ? run->size / scale() : run_base.pointSize;
			int style = run->set & UI_RUN_STYLE ? run->style : base_style;
			enum gfx_font_family family = run->set & UI_RUN_FAMILY ? (enum gfx_font_family)run->family : GFX_FONT_SANS;
			[out addAttribute:NSFontAttributeName value:(__bridge_transfer UIFont *)cg_font(size, family, style) range:range];
		}
		if (run->set & UI_RUN_COLOR)
			[out addAttribute:NSForegroundColorAttributeName value:color(run->color) range:range];
		if (run->set & UI_RUN_BACKGROUND)
			[out addAttribute:NSBackgroundColorAttributeName value:color(run->background) range:range];
		if (run->set & UI_RUN_UNDERLINE)
			[out addAttribute:NSUnderlineStyleAttributeName value:@(NSUnderlineStyleSingle) range:range];
		if (run->set & UI_RUN_STRIKE)
			[out addAttribute:NSStrikethroughStyleAttributeName value:@(NSUnderlineStyleSingle) range:range];
		if (run->set & UI_RUN_BASELINE) // TextPaint's shift is down, UIKit's offset up
			[out addAttribute:NSBaselineOffsetAttributeName value:@(-run->baseline_shift / scale()) range:range];
		if (run->set & UI_RUN_SCALE_X && run->scale_x > 0)
			[out addAttribute:NSExpansionAttributeName value:@(logf(run->scale_x)) range:range];
	}
	return out;
}

// styled_runs in a paragraph of that alignment
static NSAttributedString *styled(NSString *text, NSData *runs, UIFont *base_font, UIColor *base_color, NSTextAlignment alignment)
{
	NSMutableAttributedString *out = styled_runs(text, runs, base_font, base_color);
	NSMutableParagraphStyle *paragraph = [NSMutableParagraphStyle new];
	paragraph.alignment = alignment;
	[out addAttribute:NSParagraphStyleAttributeName value:paragraph range:NSMakeRange(0, out.length)];
	return out;
}

// dispatched under the lock: no op that finds the queue closed gets ahead of the last batch
static void flush_locked(struct uikit_app *ui)
{
	void *pending = ui->pending;
	ui->pending = NULL;
	if (!pending)
		return;
	atomic_fetch_add(&ui->batches_in_flight, 1);
	dispatch_async(dispatch_get_main_queue(), ^{
		// the only reference: the ops hold views, whose last release has to be on this thread
		NSArray<dispatch_block_t> *ops = CFBridgingRelease(pending);
		for (dispatch_block_t op in ops)
			op();
		atomic_fetch_sub(&ui->batches_in_flight, 1);
	});
}

static void flush(struct uikit_app *ui)
{
	pthread_mutex_lock(&ui->pending_lock);
	flush_locked(ui);
	pthread_mutex_unlock(&ui->pending_lock);
}

static bool layout_waits(struct uikit_app *ui)
{
	bool waits = false;
	pthread_mutex_lock(&apps_lock);
	for (size_t i = 0; i < ui->n_windows; i++)
		waits |= ui->windows[i]->layout_pending;
	pthread_mutex_unlock(&apps_lock);
	return waits;
}

static void flush_post(void *data)
{
	struct uikit_app *ui = data;
	@autoreleasepool {
		pthread_mutex_lock(&ui->pending_lock);
		ui->flush_posted = false;
		pthread_mutex_unlock(&ui->pending_lock);
		if (!layout_waits(ui)) // the pass flushes, with its frames
			flush(ui);
	}
}

void uikit_enqueue(struct atl_app *app, dispatch_block_t op)
{
	if (!app) { // a view made on a thread of no app: no app's batch to wait for
		dispatch_async(dispatch_get_main_queue(), op);
		return;
	}
	struct uikit_app *ui = atl_app_ui(app);
	pthread_mutex_lock(&ui->pending_lock);
	if (ui->closed) {
		dispatch_async(dispatch_get_main_queue(), op);
		pthread_mutex_unlock(&ui->pending_lock);
		return;
	}
	if (!ui->pending) {
		@autoreleasepool { // callers on an Android main thread have none
			ui->pending = (void *)CFBridgingRetain([NSMutableArray array]);
		}
	}
	[(__bridge NSMutableArray<dispatch_block_t> *)ui->pending addObject:op];
	bool post = !ui->flush_posted;
	ui->flush_posted = true;
	pthread_mutex_unlock(&ui->pending_lock);
	if (post && !loop_main_post(atl_app_loop(app), flush_post, ui)) {
		pthread_mutex_lock(&ui->pending_lock);
		ui->flush_posted = false;
		pthread_mutex_unlock(&ui->pending_lock);
	}
}

struct atl_app *uikit_app_of(void *surface)
{
	struct atl_app *found = NULL;
	pthread_mutex_lock(&apps_lock);
	for (size_t i = 0; i < n_apps && !found; i++) {
		struct uikit_app *ui = apps[i];
		for (size_t j = 0; j < ui->n_windows; j++) {
			if (ui->windows[j]->surface == surface) {
				found = ui->app;
				break;
			}
		}
	}
	pthread_mutex_unlock(&apps_lock);
	return found;
}

void *uikit_input_of(struct atl_app *app)
{
	struct uikit_app *ui = atl_app_ui(app);
	return ui ? ui->input : NULL;
}

struct ui_window *uikit_window_of(struct atl_app *app, void *surface)
{
	struct uikit_app *ui = atl_app_ui(app);
	struct ui_window *found = NULL;
	pthread_mutex_lock(&apps_lock);
	for (size_t i = 0; i < ui->n_windows && !found; i++) {
		if (ui->windows[i]->surface == surface)
			found = ui->windows[i];
	}
	pthread_mutex_unlock(&apps_lock);
	return found;
}

UIView *uikit_surface(struct ui_window *window)
{
	pthread_mutex_lock(&apps_lock);
	UIView *surface = (__bridge UIView *)window->surface;
	pthread_mutex_unlock(&apps_lock);
	return surface;
}

void *records_host_view(struct ui_window *window)
{
	return (void *)CFBridgingRetain(uikit_surface(window));
}

void records_window_created(struct ui_window *window, void *surface_view)
{
	struct atl_app *app = window->app;
	pthread_mutex_lock(&apps_lock);
	if (!atl_app_ui(app)) {
		struct uikit_app *ui = calloc(1, sizeof(*ui));
		ui->app = app;
		pthread_mutex_init(&ui->pending_lock, NULL);
		ui->input = input_new();
		apps = realloc(apps, (n_apps + 1) * sizeof(*apps));
		apps[n_apps++] = ui;
		atl_app_set_ui(app, ui);
	}
	struct uikit_app *ui = atl_app_ui(app);
	ui->windows = realloc(ui->windows, (ui->n_windows + 1) * sizeof(*ui->windows));
	ui->windows[ui->n_windows++] = window;
	if (surface_view)
		window->surface = (void *)CFRetain(surface_view);
	pthread_mutex_unlock(&apps_lock);
}

void records_view_created(struct ui_view *view)
{
	@autoreleasepool {
		enum node_kind kind = view->kind;
		bool horizontal = view->horizontal;
		bool is_button = view->is_button, edit = view->edit;
		enum ui_button button = view->button;
		uikit_enqueue(view_app(view), ^{
			UIView *created;
			if (kind == NODE_TEXT && is_button) {
				created = [[ATLButton alloc] initWithRecord:view kind:button];
			} else if (kind == NODE_TEXT && edit) {
				ATLEditField *field = [ATLEditField new];
				field.atlState.record = view;
				field.atlState.box = calloc(1, sizeof(struct edit_report_box));
				field.atlState.box->view = view;
				created = field;
			} else if (kind == NODE_TEXT) {
				ATLLabel *label = [ATLLabel new];
				label.numberOfLines = 0;
				created = label;
			} else if (kind == NODE_PROGRESS) {
				created = [ATLProgress new];
			} else if (kind == NODE_SCROLL) {
				created = [[ATLScrollView alloc] initWithRecord:view horizontal:horizontal];
			} else {
				created = [ATLView new];
				created.clipsToBounds = YES; // ViewGroup's clipChildren
			}
			created.multipleTouchEnabled = YES;
			view->native = (void *)CFBridgingRetain(created);
		});
	}
}

void records_child_added(struct ui_view *parent, struct ui_view *child, size_t index)
{
	@autoreleasepool {
		uikit_enqueue(view_app(parent), ^{
			[native(parent) insertSubview:native(child) atIndex:index];
		});
	}
}

void records_child_removed(struct ui_view *parent, struct ui_view *child)
{
	@autoreleasepool {
		uikit_enqueue(view_app(parent), ^{
			UIView *removed = native(child);
			if (removed.superview == native(parent)) // UIKit moves a view added to a second parent
				[removed removeFromSuperview];
		});
	}
}

static void free_record(void *data)
{
	struct ui_view *view = data;
	if (view->edit)
		edit_box_free(view->native);
	else
		free(view->native); // a scroll node's report, else NULL
	free(view);
}

// after every block queued before it, so no block reads the record once it is freed; then back on
// the Android thread, after the scroll reports UIKit posted before
void records_view_freed(struct ui_view *view)
{
	@autoreleasepool {
		uikit_enqueue(view_app(view), ^{
			UIView *freed = CFBridgingRelease(view->native);
			struct scroll_report *report = NULL;
			if ([freed isKindOfClass:[ATLScrollView class]]) {
				((ATLScrollView *)freed).delegate = nil;
				report = ((ATLScrollView *)freed).report;
			}
			if ([freed isKindOfClass:[ATLButton class]]) // VoiceOver may still hold it
				[(ATLButton *)freed detachRecord];
			if ([freed conformsToProtocol:@protocol(ATLEditor)]) {
				ATLEditState *state = ((id<ATLEditor>)freed).atlState;
				state.record = NULL;
				report = (struct scroll_report *)state.box;
				state.box = NULL;
				if (keyboard_field == freed)
					keyboard_field = nil;
			}
			java_moves(^{
				[freed removeFromSuperview];
			});
			view->native = report;
			if (!loop_main_post(view_loop(view), free_record, view))
				free_record(view);
		});
	}
}

// UIKit's thread: the surface's overlay container, nil before its first window over the activities
static ATLOverlayContainer *find_overlay(UIView *surface)
{
	for (UIView *view in surface.subviews) {
		if ([view isKindOfClass:ATLOverlayContainer.class])
			return (ATLOverlayContainer *)view;
	}
	return nil;
}

// UIKit's thread: the shown activity's root, the frontmost subview under the overlay
static UIView *front_root(UIView *surface)
{
	for (UIView *view in surface.subviews.reverseObjectEnumerator) {
		if (![view isKindOfClass:ATLOverlayContainer.class])
			return view;
	}
	return nil;
}

void records_root_added(struct ui_window *window, struct ui_view *root)
{
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		if (!surface)
			return;
		uikit_enqueue(window->app, ^{
			ATLView *added = (ATLView *)native(root);
			added.hidden = YES;
			added.atlRoot = YES;
			UIView *overlay = find_overlay(surface);
			if (overlay)
				[surface insertSubview:added belowSubview:overlay];
			else
				[surface addSubview:added];
		});
	}
}

void records_root_shown(struct ui_window *window, struct ui_view *root)
{
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		if (!surface)
			return;
		bool visible = root->visibility == UI_VIEW_VISIBLE;
		uikit_enqueue(window->app, ^{
			UIView *shown = native(root);
			ATLOverlayContainer *overlay = find_overlay(surface);
			for (UIView *other in surface.subviews) {
				if (other != overlay)
					other.hidden = other != shown || !visible;
			}
			[surface bringSubviewToFront:shown];
			if (overlay)
				[surface bringSubviewToFront:overlay];
			// a window over the activities keeps the keys
			if (!overlay || ![overlay.keyRoot isDescendantOfView:overlay]) {
				overlay.keyRoot = shown;
				root_take_responder(shown);
			}
		});
	}
}

struct shown_root {
	struct ui_view *view; // NULL: a plain alert
	float dim;            // without DIM_BEHIND: 0
	bool alert_dim;       // a panel's: the system alert's
	bool modal;           // touch-modal: VoiceOver stays in it, touches outside it are its own
	bool focusable;       // it takes the keys
	bool touchable;       // without: touches go through to what is below (a toast)
};

void records_roots_changed(struct ui_window *window)
{
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		if (!surface)
			return;
		size_t n = window->n_roots;
		struct shown_root *shown = malloc((n ? n : 1) * sizeof(*shown));
		NSMutableArray *alerts = [NSMutableArray array]; // per root: its ATLDialog, or NSNull
		for (size_t i = 0; i < n; i++) {
			const struct ui_root *root = &window->roots[i];
			int flags = root->layout.flags;
			shown[i] = (struct shown_root){
				.view = root->view,
				.dim = flags & UI_WINDOW_DIM_BEHIND ? root->layout.dim_amount : 0,
				.alert_dim = flags & UI_WINDOW_DIM_BEHIND && root->chrome,
				.modal = !(flags & (UI_WINDOW_NOT_FOCUSABLE | UI_WINDOW_NOT_TOUCH_MODAL)),
				.focusable = !(flags & UI_WINDOW_NOT_FOCUSABLE),
				.touchable = !(flags & UI_WINDOW_NOT_TOUCHABLE),
			};
			[alerts addObject:root->chrome ? (id)uikit_dialog_of(root->chrome) : NSNull.null];
		}
		uikit_enqueue(window->app, ^{
			ATLOverlayContainer *overlay = find_overlay(surface);
			if (!overlay) {
				overlay = [[ATLOverlayContainer alloc] initWithFrame:surface.bounds];
				overlay.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
				[surface addSubview:overlay];
				[surface addGestureRecognizer:[[ATLOutsideWatch alloc] init]];
			}
			NSMutableArray<UIView *> *containers = [NSMutableArray array];
			UIView *key_root = nil;
			CGFloat seen = 1; // of the status bar through the dims
			bool above = false; // a window with a root, not one touches go through, is above this one
			for (size_t i = n; i-- > 0;) {
				if (alerts[i] != NSNull.null)
					uikit_dialog_set_rank(alerts[i], (int)i);
				if (alerts[i] != NSNull.null && !shown[i].view)
					uikit_dialog_set_covered(alerts[i], above);
				above |= shown[i].view && shown[i].touchable;
			}
			for (size_t i = 0; i < n; i++) {
				if (!shown[i].view) // a plain alert: dialog.m presents it
					continue;
				UIView *root = native(shown[i].view);
				ATLWindowContainer *container = (ATLWindowContainer *)root.superview;
				if (![container isKindOfClass:ATLWindowContainer.class]) {
					container = [[ATLWindowContainer alloc] initWithFrame:overlay.bounds];
					container.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
					[container addSubview:root];
					if ([root isKindOfClass:ATLView.class])
						((ATLView *)root).atlRoot = YES;
				}
				bool catches = shown[i].dim > 0 || (shown[i].modal && shown[i].touchable); // native controls under it get nothing
				if (catches && !container.dim) {
					container.dim = [[ATLDimView alloc] initWithFrame:container.bounds];
					container.dim.autoresizingMask = UIViewAutoresizingFlexibleWidth | UIViewAutoresizingFlexibleHeight;
					[container insertSubview:container.dim atIndex:0];
				} else if (!catches && container.dim) {
					[container.dim removeFromSuperview];
					container.dim = nil;
				}
				container.userInteractionEnabled = shown[i].touchable;
				UIColor *dim = shown[i].alert_dim ? [panel_dim_color() resolvedColorWithTraitCollection:surface.traitCollection]
				                                  : [UIColor colorWithWhite:0 alpha:shown[i].dim];
				container.dim.backgroundColor = shown[i].alert_dim ? panel_dim_color() : dim;
				UIView *panel = alerts[i] != NSNull.null ? uikit_dialog_panel(alerts[i]) : nil;
				if (panel != container.panel) {
					[container.panel removeFromSuperview];
					container.panel = panel;
					if (panel)
						[container insertSubview:panel belowSubview:root];
				}
				container.accessibilityViewIsModal = NO; // the topmost modal one, below
				[overlay addSubview:container]; // in order: the topmost last
				[containers addObject:container];
				if (shown[i].focusable)
					key_root = root;
				CGFloat alpha = 0;
				[dim getWhite:NULL alpha:&alpha];
				seen *= 1 - alpha;
			}
			for (UIView *old in overlay.subviews.copy) {
				if (![containers containsObject:old])
					[old removeFromSuperview];
			}
			/* VoiceOver stays in the topmost touch-modal window and the windows above it: a
			 * container's modality hides the other containers, the overlay's the activity */
			bool modal = false;
			for (size_t i = n, c = containers.count; i-- > 0;) {
				if (!shown[i].view)
					continue;
				c--;
				if (shown[i].modal && !modal) {
					modal = true;
					containers[c].accessibilityViewIsModal = c == containers.count - 1;
				}
			}
			overlay.accessibilityViewIsModal = modal;
			free(shown);
			if (!key_root)
				key_root = front_root(surface);
			if (key_root != overlay.keyRoot) {
				overlay.keyRoot = key_root;
				if (key_root && !key_root.hidden)
					root_take_responder(key_root);
			}
			if ([surface respondsToSelector:@selector(atlDimChanged:)])
				[(id<ATLSurface>)surface atlDimChanged:1 - seen];
		});
	}
}

void records_root_removed(struct ui_window *window, struct ui_view *root)
{
	if (window->dialog)
		return;
	@autoreleasepool {
		uikit_enqueue(window->app, ^{
			[native(root) removeFromSuperview];
		});
	}
}

void records_frame_changed(struct ui_window *window)
{
	struct ui_frame frame = window->frame;
	@autoreleasepool {
		UIView *surface = uikit_surface(window);
		if (!surface)
			return;
		uikit_enqueue(window->app, ^{
			surface.backgroundColor = frame.background ? color(frame.background) : nil;
			if ([surface conformsToProtocol:@protocol(ATLSurface)])
				[(id<ATLSurface>)surface atlFrameChanged:frame.has_color ? color(frame.color) : nil
				                                         light:frame.light
				                                    fullscreen:frame.fullscreen
				                                      coverTop:frame.cover_top
				                                hideNavigation:frame.hide_navigation
				                                     immersive:frame.immersive];
		});
	}
}

/* Takes the surface off the window, for the first caller: the app's main thread at its end, or another one
 * when that is left over. */
static void surface_off(struct ui_window *window)
{
	struct uikit_app *ui = atl_app_ui(window->app);
	pthread_mutex_lock(&apps_lock);
	for (size_t i = 0; i < ui->n_windows; i++) {
		if (ui->windows[i] == window) {
			ui->windows[i] = ui->windows[--ui->n_windows];
			break;
		}
	}
	bool last = !ui->n_windows;
	void *closed = window->surface;
	window->surface = NULL;
	pthread_mutex_unlock(&apps_lock);
	@autoreleasepool {
		if (closed) {
			uikit_enqueue(window->app, ^{
				uikit_toast_surface_closed((__bridge UIView *)closed);
				CFRelease(closed);
			});
		}
		pthread_mutex_lock(&ui->pending_lock);
		flush_locked(ui);
		ui->closed |= last;
		pthread_mutex_unlock(&ui->pending_lock);
	}
}

void records_window_closed(struct ui_window *window)
{
	surface_off(window);
}

void records_window_detached(struct ui_window *window)
{
	surface_off(window);
}

void ui_app_ending(struct atl_app *app)
{
	@autoreleasepool {
		NSMutableArray<UIView *> *surfaces = [NSMutableArray array];
		pthread_mutex_lock(&apps_lock);
		struct uikit_app *ui = NULL; // atl_app_ui's: the main thread may be setting it now
		for (size_t i = 0; i < n_apps && !ui; i++)
			ui = apps[i]->app == app ? apps[i] : NULL;
		for (size_t i = 0; ui && i < ui->n_windows; i++) {
			if (ui->windows[i]->surface)
				[surfaces addObject:(__bridge UIView *)ui->windows[i]->surface];
		}
		pthread_mutex_unlock(&apps_lock);
		if (!ui)
			return;
		dispatch_async(dispatch_get_main_queue(), ^{
			for (UIView *surface in surfaces)
				uikit_toast_surface_closed(surface);
			uikit_dialogs_app_ending(app);
		});
	}
}

void records_padding_changed(struct ui_view *view)
{
	if (view->kind != NODE_TEXT) // Java lays out a ViewGroup's padding
		return;
	CGFloat s = scale();
	UIEdgeInsets padding = UIEdgeInsetsMake(view->padding_top / s, view->padding_left / s, view->padding_bottom / s, view->padding_right / s);
	@autoreleasepool {
		uikit_enqueue(view_app(view), ^{
			[(id<ATLText>)native(view) atlSetPadding:padding];
		});
	}
}

void records_background_changed(struct ui_view *view, uint32_t argb)
{
	@autoreleasepool {
		bool has_background = view->has_background;
		uikit_enqueue(view_app(view), ^{
			UIView *changed = native(view);
			changed.backgroundColor = color(argb);
			if ([changed isKindOfClass:[ATLButton class]])
				((ATLButton *)changed).hasBackground = has_background;
		});
	}
}

void records_progress_changed(struct ui_view *view)
{
	@autoreleasepool {
		float fraction = view->fraction;
		bool indeterminate = view->indeterminate;
		uikit_enqueue(view_app(view), ^{
			[(ATLProgress *)native(view) atlSetFraction:fraction indeterminate:indeterminate];
		});
	}
}

/* UIKit's thread. Enabled stops a view's own input, not its children's: a view whose touches go to
 * Java keeps them, Java applies it; a toolkit control takes it */
static void set_enabled(UIView *view, bool enabled)
{
	view.userInteractionEnabled = enabled || [view respondsToSelector:@selector(atlForwardsTouches)];
	if ([view isKindOfClass:[ATLButton class]])
		((ATLButton *)view).enabled = enabled;
	if ([view isKindOfClass:[UITextField class]])
		((UITextField *)view).enabled = enabled;
}

void records_visibility_changed(struct ui_view *view)
{
	@autoreleasepool {
		bool hidden = view->visibility != UI_VIEW_VISIBLE;
		CGFloat alpha = view->alpha;
		bool enabled = view->enabled;
		UIView *surface = view->window ? uikit_surface(view->window) : nil;
		uikit_enqueue(view_app(view), ^{
			UIView *changed = native(view);
			// activity roots: only the front one (records_root_shown) shows
			bool behind = surface && changed.superview == surface && changed != front_root(surface);
			changed.hidden = hidden || behind;
			changed.alpha = alpha;
			set_enabled(changed, enabled);
		});
	}
}

static NSTextAlignment text_alignment(int alignment)
{
	return alignment == UI_TEXT_ALIGN_CENTER ? NSTextAlignmentCenter : alignment == UI_TEXT_ALIGN_END ? NSTextAlignmentRight : NSTextAlignmentNatural;
}

void records_text_changed(struct ui_view *view)
{
	@autoreleasepool {
		NSString *text = [NSString stringWithUTF8String:view->text] ?: @"";
		NSData *runs = runs_data(view);
		float size = view->text_size;
		int style = view->text_style;
		NSTextAlignment alignment = text_alignment(view->alignment);
		int max_lines = view->max_lines > 0 ? view->max_lines : 0;
		enum ui_ellipsize ellipsize = view->ellipsize;
		uikit_enqueue(view_app(view), ^{
			UIView<ATLText> *text_view = (UIView<ATLText> *)native(view);
			[text_view atlSetText:text runs:runs font:font(size, style) alignment:alignment];
			if ([text_view respondsToSelector:@selector(atlSetMaxLines:ellipsize:)])
				[text_view atlSetMaxLines:max_lines ellipsize:ellipsize];
		});
	}
}

void records_text_color_changed(struct ui_view *view, uint32_t argb)
{
	@autoreleasepool {
		uikit_enqueue(view_app(view), ^{
			[(id<ATLText>)native(view) atlSetColor:color(argb)];
		});
	}
}

void records_button_changed(struct ui_view *view)
{
	@autoreleasepool {
		bool pressed = view->pressed, checked = view->checked;
		uikit_enqueue(view_app(view), ^{
			[(ATLButton *)native(view) atlSetPressed:pressed checked:checked];
		});
	}
}

void records_text_extent(struct ui_view *view, int max_width, int *width, int *height)
{
	@autoreleasepool {
		NSString *text = [NSString stringWithUTF8String:view->text] ?: @"";
		NSData *runs = runs_data(view);
		float size = view->text_size;
		int style = view->text_style;
		CGFloat s = scale();
		bool is_button = view->is_button, has_background = view->has_background;
		UIEdgeInsets padding = UIEdgeInsetsMake(view->padding_top / s, view->padding_left / s, view->padding_bottom / s, view->padding_right / s);
		bool edit = view->edit, multiline = view->edit_config.multiline, selectable = view->selectable;
		int min_lines = view->min_lines, max_lines = view->max_lines > 0 ? view->max_lines : 0;
		enum ui_ellipsize ellipsize = view->ellipsize;
		NSString *hint = view->edit_config.hint ? [NSString stringWithUTF8String:view->edit_config.hint] : nil;
		enum ui_button button = view->button;
		__block CGSize fit;
		// a view of its own: the record's view may still wait for queued changes
		dispatch_sync(dispatch_get_main_queue(), ^{
			CGFloat width = max_width < 0 ? CGFLOAT_MAX : max_width / s;
			if (is_button) {
				static ATLButton *scratches[UI_BUTTON_SWITCH + 1];
				if (!scratches[button])
					scratches[button] = [[ATLButton alloc] initWithRecord:NULL kind:button];
				ATLButton *scratch = scratches[button];
				scratch.hasBackground = has_background;
				[scratch atlSetPadding:padding];
				[scratch atlSetText:text runs:runs font:font(size, style) alignment:NSTextAlignmentNatural];
				fit = [scratch contentSizeThatFits:width];
				return;
			}
			if (edit || selectable) {
				static UITextField *field;
				static UITextView *area;
				if (!field) {
					field = [UITextField new];
					area = [UITextView new]; // as ATLEditView and ATLSelectableText lay out
					area.scrollEnabled = NO;
					area.textContainerInset = UIEdgeInsetsZero;
					area.textContainer.lineFragmentPadding = 0;
				}
				UIView *scratch = edit && !multiline ? field : area;
				UIFont *scratch_font = font(size, style);
				CGSize bound = CGSizeMake(width, CGFLOAT_MAX);
				fit = CGSizeZero;
				for (NSString *shown in hint && edit ? @[text, hint] : @[text]) {
					// an empty UITextField measures taller (22 pt at 14 pt) than one with text (18.7)
					NSString *measured = shown.length ? shown : @" ";
					if (scratch == field) {
						field.font = scratch_font;
						field.text = measured;
					} else if (runs && shown == text) {
						area.attributedText = styled(measured, runs, scratch_font, nil, NSTextAlignmentNatural);
					} else {
						area.font = scratch_font;
						area.text = measured;
					}
					CGSize size = [scratch sizeThatFits:bound];
					fit = CGSizeMake(MAX(fit.width, size.width), MAX(fit.height, size.height));
				}
				fit.height = MAX(fit.height, scratch_font.lineHeight); // a field keeps one line's height
				if (max_lines && scratch == area) // a multi-line field scrolls the rest
					fit.height = MIN(fit.height, max_lines * scratch_font.lineHeight);
				fit.height = MAX(fit.height, min_lines * scratch_font.lineHeight);
				return;
			}
			static ATLLabel *scratch;
			if (!scratch)
				scratch = [ATLLabel new];
			[scratch atlSetMaxLines:max_lines ellipsize:ellipsize];
			[scratch atlSetText:text runs:runs font:font(size, style) alignment:NSTextAlignmentNatural];
			fit = [scratch sizeThatFits:CGSizeMake(width, CGFLOAT_MAX)];
			if (!text.length) // a TextView keeps one line's height
				fit.height = scratch.font.lineHeight;
			fit.height = MAX(fit.height, min_lines * scratch.font.lineHeight);
		});
		*width = ceil(fit.width * s);
		*height = ceil(fit.height * s);
		if (max_width >= 0 && *width > max_width)
			*width = max_width;
	}
}

struct frame {
	struct ui_view *view;
	CGRect rect;    // pt
	CGSize content; // a scroll node's: its child's size
};

static size_t count_views(struct ui_view *view)
{
	size_t count = 1;
	for (size_t i = 0; i < view->n_children; i++)
		count += count_views(view->children[i]);
	return count;
}

static void collect_frames(struct ui_view *view, CGFloat s, struct frame **next)
{
	CGSize content = CGSizeZero;
	if (view->kind == NODE_SCROLL && view->n_children) {
		// Android's extent: the child's size and the node's padding (margins don't count), along its axis
		struct ui_view *child = view->children[0];
		int width = view->horizontal ? view->padding_left + child->right - child->left + view->padding_right : view->right - view->left;
		int height = view->horizontal ? view->bottom - view->top : view->padding_top + child->bottom - child->top + view->padding_bottom;
		content = CGSizeMake(width / s, height / s);
	}
	*(*next)++ = (struct frame){view, CGRectMake(view->left / s, view->top / s, (view->right - view->left) / s, (view->bottom - view->top) / s), content};
	for (size_t i = 0; i < view->n_children; i++)
		collect_frames(view->children[i], s, next);
}

// the frames of the shown root's views and the windows' over it, to UIKit with the next flush
static void push_frames(struct ui_window *window)
{
	window->frames_moved = false;
	if (window->dialog || (!window->shown && !window->n_roots))
		return;
	size_t count = window->shown ? count_views(window->shown) : 0;
	for (size_t i = 0; i < window->n_roots; i++)
		count += window->roots[i].view ? count_views(window->roots[i].view) : 0;
	struct frame *frames = malloc((count ? count : 1) * sizeof(*frames)), *next = frames;
	CGFloat s = scale();
	if (window->shown)
		collect_frames(window->shown, s, &next);
	NSMutableArray *panels = [NSMutableArray array]; // an alert, its panel's frame, its root's, its room's height
	for (size_t i = 0; i < window->n_roots; i++) {
		if (!window->roots[i].view)
			continue;
		struct frame *root = next;
		collect_frames(window->roots[i].view, s, &next);
		const struct atl_window_frame *placed = windows_frame(window->roots[i].window);
		root->rect.origin = CGPointMake(placed->left / s, placed->top / s); // in its container, at the surface's origin
		if (window->roots[i].chrome) {
			const struct atl_window_frame *panel = windows_panel(window->roots[i].window);
			[panels addObject:uikit_dialog_of(window->roots[i].chrome)];
			[panels addObject:[NSValue valueWithCGRect:CGRectMake(panel->left / s, panel->top / s, panel->width / s, panel->height / s)]];
			[panels addObject:[NSValue valueWithCGRect:root->rect]];
			[panels addObject:@(windows_container(window->roots[i].window)->height / s)]; // the room windows_place gave the chrome
		}
	}
	uikit_enqueue(window->app, ^{
		for (size_t i = 0; i < count; i++) {
			UIView *framed = native(frames[i].view);
			framed.frame = frames[i].rect;
			if (frames[i].view->kind == NODE_SCROLL)
				((UIScrollView *)framed).contentSize = frames[i].content;
		}
		free(frames);
		for (NSUInteger i = 0; i < panels.count; i += 4) {
			ATLPanelView *panel = (ATLPanelView *)uikit_dialog_panel(panels[i]);
			CGRect frame = [panels[i + 1] CGRectValue], root = [panels[i + 2] CGRectValue];
			CGFloat room = [panels[i + 3] doubleValue];
			CGFloat footer = [panel atlFooterHeightForWidth:frame.size.width];
			panel.atlHeaderCap = atl_alert_header_cap(room - 2 * panel_margin, footer, panel.atlContent); // as ui_dialog_chrome
			panel.frame = frame;
			[panel setNeedsLayout];
#ifdef ATL_TEST_HOOKS
			// records' chrome against the shown panel's parts: a drift between them clips content
			CGFloat top = CGRectGetMinY(root) - CGRectGetMinY(frame), bottom = CGRectGetMaxY(frame) - CGRectGetMaxY(root);
			CGFloat header = [panel atlHeaderHeightForWidth:frame.size.width cap:panel.atlHeaderCap];
			printf("dialog: chrome measured %.1f,%.1f laid out %.1f,%.1f%s\n", top, bottom, header, footer,
			       fabs(top - header) <= 1 && fabs(bottom - footer) <= 1 ? " ok" : " differs");
			fflush(stdout);
#endif
		}
	});
}

void records_layout_done(struct ui_window *window)
{
	@autoreleasepool {
		push_frames(window);
		flush(atl_app_ui(window->app));
	}
}

/* Draw passes run at most once per frame: one CADisplayLink on UIKit's thread, paused while no view
 * waits, posts each waiting app's pass to its main thread. An app whose last batch UIKit hasn't run
 * skips the frame, so UIKit's thread never waits and batches don't pile up behind it. */

static CADisplayLink *frame_link; // UIKit's thread

static void frame_post(void *data)
{
	struct uikit_app *ui = data;
	@autoreleasepool {
		pthread_mutex_lock(&apps_lock);
		size_t n = ui->n_windows;
		struct ui_window **windows = malloc((n ? n : 1) * sizeof(*windows));
		memcpy(windows, ui->windows, n * sizeof(*windows));
		pthread_mutex_unlock(&apps_lock);
		for (size_t i = 0; i < n; i++)
			records_draw_pass(windows[i]);
		free(windows);
	}
}

@interface ATLFrameTarget : NSObject
@end

@implementation ATLFrameTarget
- (void)tick:(CADisplayLink *)link
{
	bool waiting = false;
	pthread_mutex_lock(&apps_lock);
	for (size_t i = 0; i < n_apps; i++) {
		struct uikit_app *ui = apps[i];
		if (!atomic_load(&ui->draw_wanted))
			continue;
		if (atomic_load(&ui->batches_in_flight)) {
			waiting = true;
			continue;
		}
		atomic_store(&ui->draw_wanted, false);
		loop_main_post(atl_app_loop(ui->app), frame_post, ui);
	}
	pthread_mutex_unlock(&apps_lock);
	if (!waiting)
		link.paused = YES;
}
@end

void records_draw_wanted(struct ui_window *window)
{
	atomic_store(&((struct uikit_app *)atl_app_ui(window->app))->draw_wanted, true);
	@autoreleasepool {
		dispatch_async(dispatch_get_main_queue(), ^{
			if (!frame_link) {
				frame_link = [CADisplayLink displayLinkWithTarget:[ATLFrameTarget new] selector:@selector(tick:)];
				[frame_link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
			}
			frame_link.paused = NO;
		});
	}
}

// UIKit's thread
static ATLDrawLayer *draw_layer(UIView *view, bool create)
{
	for (CALayer *sublayer in view.layer.sublayers) {
		if ([sublayer isKindOfClass:[ATLDrawLayer class]])
			return (ATLDrawLayer *)sublayer;
	}
	if (!create)
		return nil;
	ATLDrawLayer *layer = [ATLDrawLayer layer];
	layer.zPosition = -1; // under the subviews, whatever index UIKit gives them
	layer.drawsAsynchronously = YES;
	[view.layer insertSublayer:layer atIndex:0];
	return layer;
}

/* UIKit's thread: what the view's last draw recorded (NULL: nothing), size in points, s px per
 * point; the layer is framed at the bounds' origin (ATLDrawLayer) */
static void show_list(UIView *view, struct gfx_canvas *list, CGSize size, CGFloat s)
{
	if ([view isKindOfClass:[ATLLabel class]]) {
		((ATLLabel *)view).list = list;
		return;
	}
	ATLDrawLayer *layer = draw_layer(view, list != NULL);
	if (!layer)
		return;
	layer.list = list;
	if (!list) {
		[layer removeFromSuperlayer];
		return;
	}
	CGPoint origin = view.bounds.origin;
	layer.contentsScale = s;
	layer.origin = origin;
	layer.frame = CGRectMake(origin.x, origin.y, size.width, size.height);
	[layer setNeedsDisplay];
}

// UIKit's thread: the view scrolled, so its draw layer shows another part of the list
static void reframe_draw_layer(UIView *view)
{
	ATLDrawLayer *layer = draw_layer(view, false);
	CGPoint origin = view.bounds.origin;
	if (!layer || !layer.list || CGPointEqualToPoint(layer.origin, origin))
		return;
	layer.origin = origin;
	layer.frame = CGRectMake(origin.x, origin.y, layer.bounds.size.width, layer.bounds.size.height);
	[layer setNeedsDisplay];
}

static struct gfx_canvas *shown_list(UIView *view, CGSize *size)
{
	if ([view isKindOfClass:[ATLLabel class]]) {
		*size = view.bounds.size;
		return ((ATLLabel *)view).list;
	}
	ATLDrawLayer *layer = draw_layer(view, false);
	*size = layer.bounds.size;
	return layer.list;
}

void records_view_drawn(struct ui_view *view)
{
	@autoreleasepool {
		if (view->list) // UIKit's replay draws its bitmaps' published copies
			cg_list_publish(view->list);
		struct gfx_canvas *list = view->list ? cg_list_ref(view->list) : NULL;
		CGFloat s = scale();
		CGSize size = CGSizeMake(view->drawn_width / s, view->drawn_height / s);
		uikit_enqueue(view_app(view), ^{
			show_list(native(view), list, size, s);
			if (list)
				gfx_canvas_free(list);
		});
	}
}

void records_draw_done(struct ui_window *window)
{
	@autoreleasepool {
		if (window->layout_pending) // the layout pass flushes, with its frames
			return;
		if (window->frames_moved)
			push_frames(window);
		flush(atl_app_ui(window->app));
	}
}

/* Not carried: this arrives on the Android thread after a posted DOWN, and UIKit's thread never
 * waits for it. With delaysContentTouches at its default a drag past the slop within about 150 ms
 * gives the child no touchesBegan, so Java would not see the DOWN in time (:=bug-tracker::ATL-142=:). */
void ui_scroll_disallow_intercept(struct ui_view *view, bool disallow) {}

// a scroll node's UIScrollView animates and reports; another view's bounds shift its subviews
void records_scroll_changed(struct ui_view *view, bool animated)
{
	@autoreleasepool {
		CGFloat s = scale();
		CGPoint offset = CGPointMake(view->scroll_x / s, view->scroll_y / s);
		bool scroll_node = view->kind == NODE_SCROLL;
		uikit_enqueue(view_app(view), ^{
			UIView *scrolled = native(view);
			if (scroll_node) {
				[(UIScrollView *)scrolled setContentOffset:offset animated:animated];
			} else {
				CGRect bounds = scrolled.bounds;
				bounds.origin = offset;
				scrolled.bounds = bounds;
				reframe_draw_layer(scrolled);
			}
		});
	}
}

/* An edit view is the mirror UITextInput reads on UIKit's thread. Each committed change reports with
 * the state it started from; a report still waiting for the Android thread takes the next one too.
 * Java's snapshot applies only when it acks the last report and no marked text is open. */

static pthread_mutex_t edit_lock = PTHREAD_MUTEX_INITIALIZER;

static void edit_box_free(struct edit_report_box *box)
{
	if (!box)
		return;
	free(box->prev);
	free(box->text);
	free(box);
}

static void deliver_edit(void *data)
{
	struct edit_report_box *box = data;
	pthread_mutex_lock(&edit_lock);
	struct atl_edit_report report = {box->prev, box->prev_start, box->prev_end, box->text, box->start, box->end, box->seq};
	box->prev = box->text = NULL;
	box->posted = false;
	pthread_mutex_unlock(&edit_lock);
	if (report.prev && report.text)
		records_edit_report(box->view, &report); // skips a freed record
	free((char *)report.prev);
	free((char *)report.text);
}

static void edit_post(void (*fn)(void *), struct ui_view *view)
{
	if (view)
		atl_input_post(view_app(view), fn, view);
}

static void action_post(void *data)
{
	struct ui_view *view = data;
	if (view->ref)
		atl_upcall_edit_action(view->ref);
}

static void focus_in_post(void *data)
{
	struct ui_view *view = data;
	if (view->ref)
		atl_upcall_edit_focus(view->ref, true, view->edit_config.tap_keyboard);
}

static void focus_out_post(void *data)
{
	struct ui_view *view = data;
	if (view->ref)
		atl_upcall_edit_focus(view->ref, false, false);
}


@implementation ATLEditState
- (instancetype)init
{
	if ((self = [super init]))
		_tapFocus = _tapKeyboard = _editable = true;
	return self;
}
@end

static NSString *editor_text(UIView<UITextInput> *editor)
{
	NSString *text = [editor isKindOfClass:[UITextField class]] ? ((UITextField *)editor).text : ((UITextView *)editor).text;
	return text ?: @"";
}

static NSRange editor_selection(UIView<UITextInput> *editor)
{
	UITextRange *range = editor.selectedTextRange;
	if (!range)
		return NSMakeRange(editor_text(editor).length, 0);
	NSInteger start = [editor offsetFromPosition:editor.beginningOfDocument toPosition:range.start];
	NSInteger end = [editor offsetFromPosition:editor.beginningOfDocument toPosition:range.end];
	return NSMakeRange(start, end - start);
}

static void editor_set(UIView<UITextInput> *editor, NSString *text, NSInteger start, NSInteger end)
{
	if (![editor_text(editor) isEqualToString:text]) {
		if ([editor isKindOfClass:[UITextField class]])
			((UITextField *)editor).text = text;
		else
			((UITextView *)editor).text = text;
	}
	UITextPosition *from = [editor positionFromPosition:editor.beginningOfDocument offset:start];
	UITextPosition *to = [editor positionFromPosition:editor.beginningOfDocument offset:end];
	if (from && to)
		editor.selectedTextRange = [editor textRangeFromPosition:from toPosition:to];
}

// a committed change goes to Java; marked text waits for its end
static void editor_changed(UIView<UITextInput> *editor, ATLEditState *state)
{
	if (state.applying || !state.record || !state.box)
		return;
	if (editor.markedTextRange) {
		state.wasMarked = true;
		return;
	}
	NSString *text = editor_text(editor);
	NSRange selection = editor_selection(editor);
	if (!state.wasMarked && [text isEqualToString:state.prev] && selection.location == (NSUInteger)state.prevStart
	    && NSMaxRange(selection) == (NSUInteger)state.prevEnd)
		return;
	state.wasMarked = false;
	struct edit_report_box *box = state.box;
	pthread_mutex_lock(&edit_lock);
	if (!box->posted) {
		free(box->prev);
		box->prev = strdup(state.prev.UTF8String);
		box->prev_start = state.prevStart;
		box->prev_end = state.prevEnd;
	}
	free(box->text);
	box->text = strdup(text.UTF8String);
	box->start = selection.location;
	box->end = NSMaxRange(selection);
	box->seq = ++state.seq;
	bool post = !box->posted;
	box->posted = true;
	pthread_mutex_unlock(&edit_lock);
	state.prev = text;
	state.prevStart = selection.location;
	state.prevEnd = NSMaxRange(selection);
	if (post && !atl_input_post(view_app(box->view), deliver_edit, box)) {
		pthread_mutex_lock(&edit_lock);
		box->posted = false;
		pthread_mutex_unlock(&edit_lock);
	}
}

static void editor_began(UIView *editor, ATLEditState *state)
{
	keyboard_field = editor;
	if (!java_moves_responder)
		edit_post(focus_in_post, state.record);
}

static void editor_input_view(UIView<UITextInput> *editor, ATLEditState *state);

// the field a tap would take: only one whose focus Java's own rule gives to a tap
static bool editor_may_begin(ATLEditState *state)
{
	return java_moves_responder || state.tapFocus;
}

// the root takes the hardware keyboard back unless another field took the responder
static void editor_ended(UIView *editor, ATLEditState *state)
{
	if (keyboard_field == editor)
		keyboard_field = nil;
	if (!java_moves_responder)
		edit_post(focus_out_post, state.record);
	if (state.javaKeyboard) {
		state.javaKeyboard = false;
		editor_input_view((UIView<UITextInput> *)editor, state);
	}
	dispatch_async(dispatch_get_main_queue(), ^{
		if (keyboard_field)
			return;
		for (UIView *root = editor.superview; root; root = root.superview) {
			if ([root isKindOfClass:[ATLView class]] && ((ATLView *)root).atlRoot && !root.hidden) {
				[root becomeFirstResponder];
				break;
			}
		}
	});
}

@interface ATLEditField () <ATLEditor, UITextFieldDelegate>
@end

@implementation ATLEditField
@synthesize atlState = _atlState;

- (instancetype)init
{
	if ((self = [super initWithFrame:CGRectZero])) {
		_atlState = [ATLEditState new];
		_atlState.prev = @"";
		self.delegate = self;
		self.borderStyle = UITextBorderStyleNone;
		[self addTarget:self action:@selector(atlChanged) forControlEvents:UIControlEventEditingChanged];
	}
	return self;
}

- (void)atlChanged
{
	editor_changed(self, _atlState);
}

- (void)textFieldDidChangeSelection:(UITextField *)textField
{
	editor_changed(self, _atlState);
}

- (BOOL)textFieldShouldBeginEditing:(UITextField *)textField
{
	return editor_may_begin(_atlState);
}

// the field's own edits (typing, a paste, a composition) apply only as Java's input type allows
- (BOOL)textField:(UITextField *)textField shouldChangeCharactersInRange:(NSRange)range replacementString:(NSString *)string
{
	return _atlState.editable;
}

- (BOOL)textFieldShouldReturn:(UITextField *)textField
{
	edit_post(action_post, _atlState.record);
	return NO;
}

- (void)atlReturn
{
	[self textFieldShouldReturn:self];
}

- (void)textFieldDidBeginEditing:(UITextField *)textField
{
	editor_began(self, _atlState);
}

- (void)textFieldDidEndEditing:(UITextField *)textField
{
	editor_changed(self, _atlState); // a composition the end commits
	editor_ended(self, _atlState);
}

- (CGRect)textRectForBounds:(CGRect)bounds
{
	return UIEdgeInsetsInsetRect(bounds, _atlState.padding);
}

- (CGRect)editingRectForBounds:(CGRect)bounds
{
	return UIEdgeInsetsInsetRect(bounds, _atlState.padding);
}

- (CGRect)placeholderRectForBounds:(CGRect)bounds
{
	return UIEdgeInsetsInsetRect(bounds, _atlState.padding);
}

// Java's text arrives through snapshots only
- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment
{
	self.font = font;
	self.textAlignment = alignment;
}

- (void)atlSetColor:(UIColor *)color
{
	self.textColor = color;
}

- (void)atlSetPadding:(UIEdgeInsets)padding
{
	_atlState.padding = padding;
	[self setNeedsLayout];
}
@end

@interface ATLEditView : UITextView <ATLEditor, UITextViewDelegate>
@end

@implementation ATLEditView {
	UILabel *_placeholder;
}
@synthesize atlState = _atlState;

- (instancetype)init
{
	if ((self = [super initWithFrame:CGRectZero textContainer:nil])) {
		_atlState = [ATLEditState new];
		_atlState.prev = @"";
		_atlState.multiline = true;
		self.delegate = self;
		self.scrollEnabled = YES; // a frame shorter than its text scrolls to the cursor
		self.backgroundColor = UIColor.clearColor;
		self.textContainerInset = UIEdgeInsetsZero;
		self.textContainer.lineFragmentPadding = 0;
		_placeholder = [UILabel new];
		_placeholder.textColor = UIColor.placeholderTextColor;
		_placeholder.numberOfLines = 0;
		[self addSubview:_placeholder];
	}
	return self;
}

- (void)atlShowPlaceholder
{
	_placeholder.text = _atlState.hint;
	_placeholder.font = self.font;
	_placeholder.hidden = self.text.length > 0;
	[self setNeedsLayout];
}

- (void)layoutSubviews
{
	[super layoutSubviews];
	CGRect inner = UIEdgeInsetsInsetRect(self.bounds, self.textContainerInset);
	CGSize size = [_placeholder sizeThatFits:CGSizeMake(inner.size.width, CGFLOAT_MAX)];
	_placeholder.frame = CGRectMake(inner.origin.x, inner.origin.y, inner.size.width, size.height);
}

- (void)textViewDidChange:(UITextView *)textView
{
	_placeholder.hidden = self.text.length > 0;
	editor_changed(self, _atlState);
}

- (void)textViewDidChangeSelection:(UITextView *)textView
{
	editor_changed(self, _atlState);
}

- (BOOL)textViewShouldBeginEditing:(UITextView *)textView
{
	return editor_may_begin(_atlState);
}

- (BOOL)textView:(UITextView *)textView shouldChangeTextInRange:(NSRange)range replacementText:(NSString *)text
{
	return _atlState.editable;
}

- (void)textViewDidBeginEditing:(UITextView *)textView
{
	editor_began(self, _atlState);
}

- (void)textViewDidEndEditing:(UITextView *)textView
{
	editor_changed(self, _atlState);
	editor_ended(self, _atlState);
}

- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment
{
	self.font = font;
	self.textAlignment = alignment;
	[self atlShowPlaceholder];
}

- (void)atlSetColor:(UIColor *)color
{
	self.textColor = color;
}

- (void)atlSetPadding:(UIEdgeInsets)padding
{
	_atlState.padding = padding;
	self.textContainerInset = padding;
}
@end

// a TextView with setTextIsSelectable: UIKit's selection and its edit menu, not editable
@interface ATLSelectableText : UITextView <ATLText>
@end

@implementation ATLSelectableText {
	NSData *_runs;
	UIFont *_atlFont;
	UIColor *_atlColor;
	NSTextAlignment _atlAlignment;
}

- (instancetype)init
{
	if ((self = [super initWithFrame:CGRectZero textContainer:nil])) {
		self.editable = NO;
		self.selectable = YES;
		self.scrollEnabled = NO;
		self.backgroundColor = UIColor.clearColor;
		self.textContainerInset = UIEdgeInsetsZero;
		self.textContainer.lineFragmentPadding = 0;
	}
	return self;
}

// the label a UILabel derives from its text, for VoiceOver and uidrive's walk; Java's font, color
// and alignment kept as ATLLabel's
- (void)atlSetText:(NSString *)text runs:(NSData *)runs font:(UIFont *)font alignment:(NSTextAlignment)alignment
{
	_runs = runs;
	_atlFont = font;
	_atlAlignment = alignment;
	if (runs) {
		self.attributedText = styled(text, runs, font, _atlColor ?: UIColor.labelColor, alignment);
	} else {
		self.text = text;
		self.font = font;
		self.textAlignment = alignment;
		self.textColor = _atlColor ?: UIColor.labelColor;
	}
	self.accessibilityLabel = text;
}

- (void)atlSetColor:(UIColor *)color
{
	_atlColor = color;
	if (_runs)
		self.attributedText = styled(self.text, _runs, _atlFont, color, _atlAlignment);
	else
		self.textColor = color;
}

- (void)atlSetPadding:(UIEdgeInsets)padding
{
	self.textContainerInset = padding;
}

- (void)atlSetMaxLines:(int)max ellipsize:(enum ui_ellipsize)ellipsize
{
	self.textContainer.maximumNumberOfLines = max;
	self.textContainer.lineBreakMode = ellipsize == UI_ELLIPSIZE_END ? NSLineBreakByTruncatingTail
	    : ellipsize == UI_ELLIPSIZE_START               ? NSLineBreakByTruncatingHead
	    : ellipsize == UI_ELLIPSIZE_MIDDLE              ? NSLineBreakByTruncatingMiddle
	                                                    : NSLineBreakByWordWrapping;
}
@end

// UIKit's thread: the keyboard's field when its root shows, else the root for the hardware keyboard
static void root_take_responder(UIView *root)
{
	if (keyboard_field && [keyboard_field isDescendantOfView:root]) {
		java_moves(^{
			[keyboard_field becomeFirstResponder];
		});
		return;
	}
	[root becomeFirstResponder];
}

/* UIKit's thread: replacement takes the old view's place, record and first responder; enabled is
 * the record's (a UILabel's own interaction is off) */
static void replace_native(struct ui_view *view, UIView *replacement, bool enabled)
{
	UIView *old = native(view);
	replacement.frame = old.frame;
	replacement.hidden = old.hidden;
	replacement.alpha = old.alpha;
	set_enabled(replacement, enabled);
	replacement.backgroundColor = old.backgroundColor;
	replacement.multipleTouchEnabled = YES;
	bool responder = old.isFirstResponder;
	if (old.superview)
		[old.superview insertSubview:replacement aboveSubview:old];
	CGSize drawn;
	struct gfx_canvas *list = shown_list(old, &drawn);
	show_list(replacement, list, drawn, scale());
	// the old editor's end of editing and the new one's start are the swap's, not the user's
	java_moves(^{
		if (keyboard_field == old)
			keyboard_field = replacement;
		[old removeFromSuperview];
		CFBridgingRelease(view->native);
		view->native = (void *)CFBridgingRetain(replacement);
		if (responder)
			[replacement becomeFirstResponder];
	});
}

// the number and phone pads have no return key: a round button floats above the pad's corner
static UIView *return_button(UIView *field, enum ui_return_key key)
{
	static NSString *const titles[] = {
		[UI_RETURN_DEFAULT] = @"Return", [UI_RETURN_DONE] = @"Done", [UI_RETURN_GO] = @"Go",
		[UI_RETURN_SEARCH] = @"Search", [UI_RETURN_NEXT] = @"Next", [UI_RETURN_SEND] = @"Send",
	};
	static NSString *const symbols[] = {
		[UI_RETURN_DEFAULT] = @"return", [UI_RETURN_DONE] = @"checkmark", [UI_RETURN_GO] = @"arrow.right",
		[UI_RETURN_SEARCH] = @"magnifyingglass", [UI_RETURN_NEXT] = @"arrow.down", [UI_RETURN_SEND] = @"arrow.up",
	};
	const CGFloat size = 44, gap = 8;
	UIButtonConfiguration *config;
	if (@available(iOS 26.0, *))
		config = [UIButtonConfiguration glassButtonConfiguration];
	else
		config = [UIButtonConfiguration grayButtonConfiguration];
	config.cornerStyle = UIButtonConfigurationCornerStyleCapsule;
	config.image = [UIImage systemImageNamed:symbols[key]];
	config.preferredSymbolConfigurationForImage = [UIImageSymbolConfiguration configurationWithTextStyle:UIFontTextStyleBody scale:UIImageSymbolScaleLarge];
	UIButton *button = [UIButton buttonWithConfiguration:config primaryAction:nil];
	[button addTarget:field action:@selector(atlReturn) forControlEvents:UIControlEventPrimaryActionTriggered];
	button.accessibilityLabel = titles[key];
	button.translatesAutoresizingMaskIntoConstraints = NO;

	UIView *holder = [[ATLPassView alloc] initWithFrame:CGRectMake(0, 0, 320, size + 2 * gap)];
	holder.backgroundColor = UIColor.clearColor;
	[holder addSubview:button];
	[NSLayoutConstraint activateConstraints:@[
		[button.widthAnchor constraintEqualToConstant:size],
		[button.heightAnchor constraintEqualToConstant:size],
		[button.trailingAnchor constraintEqualToAnchor:holder.safeAreaLayoutGuide.trailingAnchor constant:-gap],
		[button.bottomAnchor constraintEqualToAnchor:holder.bottomAnchor constant:-gap],
	]];
	return holder;
}

/* UIKit's thread: a field whose tap shows no keyboard gets an empty input view (focus and caret, no
 * system keyboard); Java's showSoftInput shows the system's until the field ends editing. */
static void editor_input_view(UIView<UITextInput> *editor, ATLEditState *state)
{
	bool bare = !state.tapKeyboard && !state.javaKeyboard;
	UIView *input = bare ? [UIView new] : nil;
	if ([editor isKindOfClass:[UITextField class]]) {
		((UITextField *)editor).inputView = input;
		((UITextField *)editor).inputAccessoryView = !bare && state.pad ? return_button(editor, state.returnKey) : nil;
	} else {
		((UITextView *)editor).inputView = input;
	}
	if (editor.isFirstResponder)
		[editor reloadInputViews];
}

static UITextAutocapitalizationType autocap_type(enum ui_autocap autocap)
{
	static const UITextAutocapitalizationType types[] = {
		[UI_AUTOCAP_NONE] = UITextAutocapitalizationTypeNone, [UI_AUTOCAP_WORDS] = UITextAutocapitalizationTypeWords,
		[UI_AUTOCAP_SENTENCES] = UITextAutocapitalizationTypeSentences, [UI_AUTOCAP_CHARACTERS] = UITextAutocapitalizationTypeAllCharacters,
	};
	return types[autocap];
}

void records_edit_config_changed(struct ui_view *view)
{
	@autoreleasepool {
		struct ui_edit_config config = view->edit_config;
		bool enabled = view->enabled;
		NSString *hint = config.hint ? [NSString stringWithUTF8String:config.hint] : nil;
		uikit_enqueue(view_app(view), ^{
			UIView<ATLEditor> *editor = (UIView<ATLEditor> *)native(view);
			ATLEditState *state = editor.atlState;
			if (state.multiline != config.multiline) {
				UIView<ATLEditor> *replacement = config.multiline ? (UIView<ATLEditor> *)[ATLEditView new] : (UIView<ATLEditor> *)[ATLEditField new];
				NSString *text = editor_text(editor);
				NSRange selection = editor_selection(editor);
				UIFont *font = [(id)editor font];
				UIColor *text_color = [(id)editor textColor];
				NSTextAlignment alignment = [(id)editor textAlignment];
				replacement.atlState = state;
				state.multiline = config.multiline;
				state.applying = true;
				[replacement atlSetText:text runs:nil font:font alignment:alignment];
				[replacement atlSetColor:text_color];
				[replacement atlSetPadding:state.padding];
				editor_set(replacement, text, selection.location, NSMaxRange(selection));
				state.applying = false;
				replace_native(view, replacement, enabled);
				editor = replacement;
			}
			static const UIKeyboardType keyboards[] = {
				[UI_KEYBOARD_TEXT] = UIKeyboardTypeDefault, [UI_KEYBOARD_NUMBER] = UIKeyboardTypeNumberPad,
				[UI_KEYBOARD_DECIMAL] = UIKeyboardTypeDecimalPad, [UI_KEYBOARD_PHONE] = UIKeyboardTypePhonePad,
				[UI_KEYBOARD_EMAIL] = UIKeyboardTypeEmailAddress, [UI_KEYBOARD_URL] = UIKeyboardTypeURL,
				[UI_KEYBOARD_DATETIME] = UIKeyboardTypeNumbersAndPunctuation,
			};
			static const UIReturnKeyType returns[] = {
				[UI_RETURN_DEFAULT] = UIReturnKeyDefault, [UI_RETURN_DONE] = UIReturnKeyDone, [UI_RETURN_GO] = UIReturnKeyGo,
				[UI_RETURN_SEARCH] = UIReturnKeySearch, [UI_RETURN_NEXT] = UIReturnKeyNext, [UI_RETURN_SEND] = UIReturnKeySend,
			};
			editor.keyboardType = keyboards[config.keyboard];
			editor.returnKeyType = returns[config.return_key];
			editor.autocapitalizationType = autocap_type(config.autocap);
			editor.autocorrectionType = config.autocorrect ? UITextAutocorrectionTypeDefault : UITextAutocorrectionTypeNo;
			editor.spellCheckingType = config.autocorrect ? UITextSpellCheckingTypeDefault : UITextSpellCheckingTypeNo;
			editor.secureTextEntry = config.hidden;
			editor.accessibilityLabel = hint;
			state.hint = hint;
			if ([editor isKindOfClass:[UITextField class]])
				((UITextField *)editor).placeholder = hint;
			else
				[(ATLEditView *)editor atlShowPlaceholder];
			state.tapFocus = config.tap_focus;
			state.tapKeyboard = config.tap_keyboard;
			state.editable = config.editable;
			state.pad = [editor isKindOfClass:[UITextField class]]
			    && (config.keyboard == UI_KEYBOARD_NUMBER || config.keyboard == UI_KEYBOARD_DECIMAL || config.keyboard == UI_KEYBOARD_PHONE);
			state.returnKey = config.return_key;
			editor_input_view(editor, state);
		});
	}
}

void records_edit_state_changed(struct ui_view *view, const char *text, int start, int end, uint32_t ack)
{
	records_edit_set(view, text, start, end);
	@autoreleasepool {
		NSString *string = [NSString stringWithUTF8String:text] ?: @"";
		uikit_enqueue(view_app(view), ^{
			UIView<ATLEditor> *editor = (UIView<ATLEditor> *)native(view);
			ATLEditState *state = editor.atlState;
			if (ack != state.seq || editor.markedTextRange)
				return; // its newer report makes Java answer again
			state.applying = true;
			editor_set(editor, string, start, end);
			if ([editor isKindOfClass:[ATLEditView class]])
				[(ATLEditView *)editor atlShowPlaceholder];
			state.applying = false;
			state.prev = string;
			state.prevStart = start;
			state.prevEnd = end;
		});
	}
}

bool records_edit_keyboard(struct ui_view *view, bool shown)
{
	@autoreleasepool {
		uikit_enqueue(view_app(view), ^{
			UIView<ATLEditor> *editor = (UIView<ATLEditor> *)native(view);
			ATLEditState *state = editor.atlState;
			java_moves(^{
				if (shown) {
					keyboard_field = editor;
					// a field whose tap shows no keyboard shows one as Java asks
					state.javaKeyboard = !state.tapKeyboard;
					editor_input_view(editor, state);
					[editor becomeFirstResponder];
				} else if (editor.isFirstResponder) {
					[editor resignFirstResponder];
				}
			});
			if (!shown && keyboard_field == editor)
				keyboard_field = nil;
		});
	}
	return true;
}

void records_selectable_changed(struct ui_view *view)
{
	@autoreleasepool {
		NSString *text = [NSString stringWithUTF8String:view->text] ?: @"";
		NSData *runs = runs_data(view);
		float size = view->text_size;
		int style = view->text_style;
		NSTextAlignment alignment = text_alignment(view->alignment);
		CGFloat s = scale();
		UIEdgeInsets padding = UIEdgeInsetsMake(view->padding_top / s, view->padding_left / s, view->padding_bottom / s, view->padding_right / s);
		bool selectable = view->selectable, enabled = view->enabled;
		int max_lines = view->max_lines > 0 ? view->max_lines : 0;
		enum ui_ellipsize ellipsize = view->ellipsize;
		bool has_color = view->has_text_color;
		uint32_t argb = view->text_color;
		uikit_enqueue(view_app(view), ^{
			UIView<ATLText> *replacement;
			if (selectable) {
				replacement = [ATLSelectableText new];
			} else {
				ATLLabel *label = [ATLLabel new];
				label.numberOfLines = 0;
				replacement = label;
			}
			[replacement atlSetText:text runs:runs font:font(size, style) alignment:alignment];
			[replacement atlSetMaxLines:max_lines ellipsize:ellipsize];
			if (has_color)
				[replacement atlSetColor:color(argb)];
			[replacement atlSetPadding:padding];
			replace_native(view, replacement, enabled);
		});
	}
}

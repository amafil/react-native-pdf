/**
 * Copyright (c) 2017-present, Wonday (@wonday.org)
 * All rights reserved.
 *
 * This source code is licensed under the MIT-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

#ifndef RNPDFPdfView_h
#define RNPDFPdfView_h

#if __has_include(<React/RCTAssert.h>)
#import <React/RCTEventDispatcher.h>
#import <React/UIView+React.h>
#else
#import "RCTEventDispatcher.h"
#import "UIView+React.h"
#endif

#ifdef RCT_NEW_ARCH_ENABLED
#import <React/RCTViewComponentView.h>
#endif

#import <PDFKit/PDFKit.h>

@class RCTEventDispatcher;

NS_CLASS_AVAILABLE_IOS(11_0) @interface RNPDFPdfView :
#ifdef RCT_NEW_ARCH_ENABLED
RCTViewComponentView
#else
UIView
#endif
<UIGestureRecognizerDelegate, UIScrollViewDelegate>
- (instancetype)initWithBridge:(RCTBridge *)bridge;
- (void)startAutoScroll:(CGFloat)pixels resumeDelay:(NSTimeInterval)resumeDelay;
- (void)stopAutoScroll;
- (BOOL)handleHardwarePageTurn:(NSString *)direction source:(NSString *)source;

@property(nonatomic, strong) NSString *path;
@property(nonatomic) int page;
@property(nonatomic) float scale;
@property(nonatomic) float minScale;
@property(nonatomic) float maxScale;
@property(nonatomic) BOOL horizontal;
@property(nonatomic) BOOL showsVerticalScrollIndicator;
@property(nonatomic) BOOL showsHorizontalScrollIndicator;
@property(nonatomic) BOOL directionalLockEnabled;
@property(nonatomic) BOOL scrollEnabled;
@property(nonatomic) BOOL enablePaging;
@property(nonatomic) BOOL enableRTL;
@property(nonatomic) BOOL enableAnnotationRendering;
@property(nonatomic) BOOL enableDoubleTapZoom;
@property(nonatomic, strong) NSString *annotations;
@property(nonatomic) BOOL annotationMode;
@property(nonatomic, strong) NSString *annotationTool;
@property(nonatomic) BOOL annotationEditable;
@property(nonatomic, strong) NSString *annotationIdMode;
@property(nonatomic, strong) NSString *annotationInkColor;
@property(nonatomic) float annotationInkThickness;
@property(nonatomic) float annotationEraserRadius;
@property(nonatomic) int fitPolicy;
@property(nonatomic) int spacing;
@property(nonatomic, strong) NSString *password;
@property(nonatomic) BOOL singlePage;

@property(nonatomic, copy) RCTBubblingEventBlock onChange;

- (void)saveAnnotations;
- (void)deleteSelectedAnnotation;
- (void)deleteAllAnnotations;
- (void)undoLastInkStroke;

@property(nonatomic, strong) NSString *selectedText;
@property(nonatomic) BOOL enableTextSelection;
@property(nonatomic, strong) PDFSelection *currentPDFSelection;

@property(nonatomic, copy) RCTBubblingEventBlock onTextSelectionChange;

@end

#endif /* RNPDFPdfView_h */

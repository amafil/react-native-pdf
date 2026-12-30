// Compiled after the production overlay by run-ink-ios.py.

// Touch stand-in for deterministic recognizer state transitions, not OS routing.
@interface InkTestTouch : NSObject
@end
@implementation InkTestTouch
- (CGPoint)locationInView:(UIView *)view { return CGPointMake(50, 50); }
@end

// UIKit owns state transitions during real event dispatch. Store state locally
// here so production touch handlers can be tested without injecting OS events.
@interface InkTestGesture : RNPDFInkGestureRecognizer {
    UIGestureRecognizerState _testState;
}
@end
@implementation InkTestGesture
- (UIGestureRecognizerState)state { return _testState; }
- (void)setState:(UIGestureRecognizerState)state { _testState = state; }
@end

static int checks = 0;
static void check(BOOL condition, NSString *name) {
    checks++;
    if (!condition) { NSLog(@"FAILED: %@", name); exit(1); }
}
static NSArray *saved(RNPDFAnnotationOverlay *overlay) {
    NSString *json = [overlay serializedDocumentJSONStringWithEditable:YES idMode:@"auto"];
    return [NSJSONSerialization JSONObjectWithData:[json dataUsingEncoding:NSUTF8StringEncoding] options:0 error:nil][@"annotations"];
}
int main() { @autoreleasepool {
    UIGraphicsImageRenderer *renderer = [[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(600, 800)];
    UIImage *image = [renderer imageWithActions:^(UIGraphicsImageRendererContext *c) { [[UIColor whiteColor] setFill]; UIRectFill(CGRectMake(0, 0, 600, 800)); }];
    PDFDocument *doc = [PDFDocument new];
    PDFPage *page = [[PDFPage alloc] initWithImage:image];
    PDFPage *page2 = [[PDFPage alloc] initWithImage:image];
    [doc insertPage:page atIndex:0]; [doc insertPage:page2 atIndex:1];
    PDFView *view = [[PDFView alloc] initWithFrame:CGRectMake(0, 0, 600, 800)]; view.document = doc;
    RNPDFAnnotationOverlay *overlay = [[RNPDFAnnotationOverlay alloc] initWithFrame:view.bounds];
    overlay.pdfView = view; overlay.pdfDocument = doc;
    NSMutableArray *events = [NSMutableArray new];
    overlay.onInkEvent = ^(NSString *event) { [events addObject:event]; };
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay beginInkAtViewPoint:CGPointMake(50,50) page:page];
    check(saved(overlay).count == 0, @"provisional stroke excluded from save");
    [overlay endInk];
    check(saved(overlay).count == 1, @"tap creates one stroke");
    check([events.lastObject isEqual:@"strokeEnd"], @"confirmed stroke event");
    check([events containsObject:@"annotationUndoStateChanged|true"], @"undo becomes available");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(80,80) page:page];
    [overlay cancelInk];
    check(saved(overlay).count == 1, @"cancel leaves prior strokes unchanged");
    check([events filteredArrayUsingPredicate:[NSPredicate predicateWithFormat:@"SELF == 'strokeEnd'"]].count == 1, @"cancel emits no strokeEnd");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(80,80) page:page2];
    [overlay appendInkPointAtViewPoint:CGPointMake(90,90) page:page];
    check(saved(overlay).count == 1, @"page boundary remains provisional");
    [overlay cancelInk];
    check(saved(overlay).count == 1, @"second finger can cancel after page boundary");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page2]; [overlay endInk];
    check(saved(overlay).count == 2, @"second-page stroke committed");
    NSString *echo = [overlay serializedDocumentJSONStringWithEditable:YES idMode:@"auto"];
    [overlay replaceAnnotationsJSONString:echo editable:YES idMode:@"auto"];
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"page"] intValue] == 1, @"undo across pages survives save echo");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page]; [overlay endInk];
    [overlay deleteAnnotation:saved(overlay).lastObject];
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 0, @"undo skips already deleted stroke");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 0 && [events.lastObject isEqual:@"annotationUndoStateChanged|false"], @"empty undo no-op");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page]; [overlay endInk];
    [overlay setAnnotationMode:NO tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1, @"session reset protects previously saved stroke");
    [overlay beginInkAtViewPoint:CGPointMake(70,70) page:page]; [overlay endInk];
    [overlay setAnnotationMode:YES tool:@"select" editable:YES idMode:@"auto"];
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1, @"tool switch keeps undo history");
    [overlay deleteAllAnnotations];
    check(saved(overlay).count == 0 && [events.lastObject isEqual:@"annotationUndoStateChanged|false"], @"clear all resets history");
    [overlay replaceAnnotationsJSONString:@"{\"annotations\":[{\"type\":\"text\"},{\"type\":\"highlight\"},{\"type\":\"ink\",\"id\":\"existing\",\"page\":1,\"points\":[]}]}" editable:YES idMode:@"auto"];
    check(saved(overlay).count == 1, @"non-Ink types ignored");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1, @"replacement document resets history");
    // A stale or misrouted gesture must never write outside Ink mode.
    for (NSNumber *pageCount in @[@1, @2]) {
        if (pageCount.intValue == 1) { [doc removePageAtIndex:1]; }
        else { [doc insertPage:page2 atIndex:1]; }
        [overlay setAnnotationMode:NO tool:@"ink" editable:YES idMode:@"auto"];
        NSUInteger count = saved(overlay).count;
        [events removeAllObjects];
        [overlay beginInkAtViewPoint:CGPointMake(50,50) page:page];
        [overlay appendInkPointAtViewPoint:CGPointMake(50,100) page:page];
        [overlay appendInkPointAtViewPoint:CGPointMake(100,100) page:page];
        [overlay endInk];
        check(saved(overlay).count == count, @"disabled mode rejects scrolling strokes regardless of page count");
        check(![events containsObject:@"strokeEnd"], @"disabled mode emits no strokeEnd");
    }
    for (NSString *restriction in @[@"mode", @"editable", @"tool"]) {
        [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
        NSUInteger count = saved(overlay).count;
        [overlay beginInkAtViewPoint:CGPointMake(50,50) page:page];
        [overlay setAnnotationMode:![restriction isEqual:@"mode"]
                             tool:[restriction isEqual:@"tool"] ? @"select" : @"ink"
                         editable:![restriction isEqual:@"editable"] idMode:@"auto"];
        [events removeAllObjects];
        [overlay appendInkPointAtViewPoint:CGPointMake(100,100) page:page];
        [overlay endInk];
        [overlay beginInkAtViewPoint:CGPointMake(50,50) page:page];
        [overlay endInk];
        check(saved(overlay).count == count, @"disabling drawing cancels active stroke and rejects late callbacks");
        check(![events containsObject:@"strokeEnd"], @"late callbacks emit no strokeEnd");
    }
    RNPDFInkGestureRecognizer *gesture = [InkTestGesture new];
    [view addGestureRecognizer:gesture];
    UIEvent *event = [UIEvent new];
    NSSet *first = [NSSet setWithObject:[InkTestTouch new]];
    NSSet *second = [NSSet setWithObject:[InkTestTouch new]];
    [gesture touchesBegan:first withEvent:event];
    check(gesture.state == UIGestureRecognizerStateBegan, @"one finger starts immediately");
    [gesture touchesMoved:first withEvent:event];
    [gesture touchesBegan:second withEvent:event];
    check(gesture.state == UIGestureRecognizerStateCancelled, @"late second finger cancels drawing");
    [gesture touchesMoved:first withEvent:event];
    [gesture touchesEnded:second withEvent:event];
    check(gesture.state == UIGestureRecognizerStateCancelled, @"remaining finger cannot restart drawing");
    RNPDFInkGestureRecognizer *twoFinger = [InkTestGesture new];
    [view addGestureRecognizer:twoFinger];
    [twoFinger touchesBegan:[first setByAddingObjectsFromSet:second] withEvent:event];
    check(twoFinger.state == UIGestureRecognizerStateFailed, @"simultaneous fingers never start drawing");

    // --- Eraser tool & unified undo checks ---
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setInkDefaultsColor:@"#111111" thickness:2.0f];
    [overlay setEraserRadius:10.0f];

    // Draw U-shaped stroke whose bounding box encloses (360..440, 150..220) without touching it.
    [overlay beginInkAtViewPoint:CGPointMake(300, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 300) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(500, 300) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(500, 100) page:page];
    [overlay endInk];
    check(saved(overlay).count == 1, @"U-shaped stroke created");

    [events removeAllObjects];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay beginEraserAtViewPoint:CGPointMake(360, 150)];
    [overlay moveEraserToViewPoint:CGPointMake(440, 220)];
    [overlay endEraser];
    check(saved(overlay).count == 1, @"swiping inside bounding box misses polyline");
    check(events.count == 0, @"empty erase emits no events");

    // Erase the U-shape provisionally: excluded from save until end, undo blocked mid-erase, cancel restores.
    [overlay beginEraserAtViewPoint:CGPointMake(300, 200)];
    check(saved(overlay).count == 1, @"provisional erase keeps stroke in draft until end");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1, @"undo is ignored while erasing");
    [overlay cancelEraser];
    check(saved(overlay).count == 1 && events.count == 0, @"cancelEraser restores stroke with no events");

    // Draw -> Erase -> Undo (restores) -> Undo (removes drawn stroke).
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(200, 100) page:page];
    [overlay endInk];
    NSString *drawnId = saved(overlay)[0][@"id"];
    [events removeAllObjects];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay beginEraserAtViewPoint:CGPointMake(150, 100)];
    [overlay endEraser];
    check(saved(overlay).count == 0, @"tap on stroke erases it");
    check([events containsObject:@"eraseEnd|1"], @"erase emits eraseEnd with count");
    check([events containsObject:@"annotationUndoStateChanged|true"], @"erase keeps undo enabled");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:drawnId], @"first undo restores erased stroke");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 0 && [events.lastObject isEqualToString:@"annotationUndoStateChanged|false"], @"second undo removes originally drawn stroke");

    // Multi-stroke single-drag erase preserves order on restore and works on pre-existing strokes.
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(200, 100) page:page];
    [overlay endInk];
    [overlay beginInkAtViewPoint:CGPointMake(100, 180) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(120, 180) page:page];
    [overlay endInk];
    [overlay beginInkAtViewPoint:CGPointMake(180, 260) page:page];
    [overlay endInk]; // single-point dot
    NSArray *idsBefore = @[saved(overlay)[0][@"id"], saved(overlay)[1][@"id"], saved(overlay)[2][@"id"]];
    // Reset session history so these behave as pre-existing saved strokes.
    [overlay setAnnotationMode:NO tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [events removeAllObjects];
    // Drag down at x=180 from y=100 to y=260: hits stroke 0 and dot stroke 2, skipping stroke 1 on the left.
    [overlay beginEraserAtViewPoint:CGPointMake(180, 100)];
    [overlay moveEraserToViewPoint:CGPointMake(180, 260)];
    [overlay endEraser];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:idsBefore[1]], @"multi-stroke drag erases hit line and single-point dot");
    check([events containsObject:@"eraseEnd|2"], @"multi-stroke drag reports exact count");
    check([events containsObject:@"annotationUndoStateChanged|true"], @"erasing pre-existing strokes enables undo");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 3, @"single undo restores all strokes from one eraser drag");
    check([saved(overlay)[0][@"id"] isEqualToString:idsBefore[0]] &&
          [saved(overlay)[1][@"id"] isEqualToString:idsBefore[1]] &&
          [saved(overlay)[2][@"id"] isEqualToString:idsBefore[2]], @"restored strokes preserve original order");
    check([events.lastObject isEqualToString:@"annotationUndoStateChanged|false"], @"undo stack empty after restoring pre-existing erase");

    // Configurable eraser radius + thick stroke half-width edge hit.
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setInkDefaultsColor:@"#E53935" thickness:24.0f];
    [overlay beginInkAtViewPoint:CGPointMake(100, 200) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(200, 200) page:page];
    [overlay endInk];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setEraserRadius:10.0f]; // threshold = 10 + 12 = 22
    [overlay beginEraserAtViewPoint:CGPointMake(150, 226)]; // dist = 26 > 22
    [overlay endEraser];
    check(saved(overlay).count == 1, @"small eraser radius misses outside stroke edge");
    [overlay setEraserRadius:20.0f]; // threshold = 20 + 12 = 32
    [overlay beginEraserAtViewPoint:CGPointMake(150, 226)]; // dist = 26 <= 32
    [overlay endEraser];
    check(saved(overlay).count == 0, @"larger eraser radius hits thick stroke edge");

    // Disabling mode/editable or switching tool mid-erase cancels pending erase and rejects late callbacks.
    for (NSString *restriction in @[@"mode", @"editable", @"tool"]) {
        [overlay deleteAllAnnotations];
        [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
        [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
        [overlay appendInkPointAtViewPoint:CGPointMake(200, 100) page:page];
        [overlay endInk];
        [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
        [overlay beginEraserAtViewPoint:CGPointMake(150, 100)];
        [overlay setAnnotationMode:![restriction isEqual:@"mode"]
                             tool:[restriction isEqual:@"tool"] ? @"ink" : @"eraser"
                         editable:![restriction isEqual:@"editable"] idMode:@"auto"];
        [events removeAllObjects];
        [overlay moveEraserToViewPoint:CGPointMake(160, 100)];
        [overlay endEraser];
        check(saved(overlay).count == 1, @"disabling eraser cancels pending erase and rejects late callbacks");
        check([events filteredArrayUsingPredicate:[NSPredicate predicateWithFormat:@"SELF BEGINSWITH 'eraseEnd'"]].count == 0, @"late eraser callbacks emit no eraseEnd");
    }

    NSLog(@"PASS: %d native Ink checks", checks);
} return 0; }

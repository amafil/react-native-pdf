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

    // --- Partial eraser tool & unified undo checks ---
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
    NSString *uStrokeId = saved(overlay)[0][@"id"];
    check(saved(overlay).count == 1, @"U-shaped stroke created");

    [events removeAllObjects];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay beginEraserAtViewPoint:CGPointMake(360, 150)];
    [overlay moveEraserToViewPoint:CGPointMake(440, 220)];
    [overlay endEraser];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:uStrokeId], @"swiping inside bounding box misses polyline");
    check(events.count == 0, @"empty erase emits no events");

    // Provisional erase: excluded from save until end, undo blocked mid-erase, cancel restores.
    [overlay beginEraserAtViewPoint:CGPointMake(300, 200)];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:uStrokeId], @"provisional partial erase keeps draft unchanged until end");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:uStrokeId], @"undo is ignored while erasing");
    [overlay cancelEraser];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:uStrokeId] && events.count == 0, @"cancelEraser restores original stroke with no events");

    // Partial middle split preserves style, opens exact gap, and supports Draw -> Split -> Undo -> Undo.
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setInkDefaultsColor:@"#E53935" thickness:4.0f];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 100) page:page];
    [overlay endInk];
    NSString *drawnId = saved(overlay)[0][@"id"];
    double origStartX = [saved(overlay)[0][@"points"][0][@"x"] doubleValue];
    double origEndX = [saved(overlay)[0][@"points"][1][@"x"] doubleValue];
    [events removeAllObjects];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setEraserRadius:10.0f]; // threshold = 10 + 4/2 = 12
    [overlay beginEraserAtViewPoint:CGPointMake(200, 100)];
    [overlay endEraser];
    NSArray *afterSplit = saved(overlay);
    check(afterSplit.count == 2, @"tapping middle of stroke splits it into 2 segments");
    double leftEndX = [afterSplit[0][@"points"][1][@"x"] doubleValue];
    double rightStartX = [afterSplit[1][@"points"][0][@"x"] doubleValue];
    check(leftEndX > origStartX && leftEndX < rightStartX && rightStartX < origEndX, @"split opens a clean gap inside original stroke bounds");
    check([afterSplit[0][@"style"][@"color"] isEqualToString:@"#E53935"] && [afterSplit[1][@"style"][@"thickness"] intValue] == 4, @"split fragments preserve original ink style");
    check([events containsObject:@"eraseEnd|1"], @"splitting 1 stroke emits eraseEnd|1");
    check([events containsObject:@"annotationUndoStateChanged|true"], @"partial erase enables undo");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:drawnId], @"first undo restores original unsplit stroke");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 0 && [events.lastObject isEqualToString:@"annotationUndoStateChanged|false"], @"second undo removes originally drawn stroke");

    // Sequential erases on split fragments: Draw -> Split -> Erase left fragment -> Undo -> Undo -> Undo.
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setInkDefaultsColor:@"#111111" thickness:2.0f];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 100) page:page];
    [overlay endInk];
    NSString *seqId = saved(overlay)[0][@"id"];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setEraserRadius:10.0f];
    [overlay beginEraserAtViewPoint:CGPointMake(200, 100)];
    [overlay endEraser];
    check(saved(overlay).count == 2, @"sequential test split into 2 fragments");
    [overlay beginEraserAtViewPoint:CGPointMake(90, 100)];
    [overlay moveEraserToViewPoint:CGPointMake(200, 100)];
    [overlay endEraser];
    check(saved(overlay).count == 1, @"erasing left fragment leaves only right fragment");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 2, @"first undo restores deleted left fragment");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:seqId], @"second undo merges back to original stroke");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 0, @"third undo removes original drawn stroke");

    // End trimming leaves 1 shortened stroke and undo restores original length.
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 100) page:page];
    [overlay endInk];
    NSString *trimOrigId = saved(overlay)[0][@"id"];
    double trimOrigEndX = [saved(overlay)[0][@"points"][1][@"x"] doubleValue];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay beginEraserAtViewPoint:CGPointMake(280, 100)];
    [overlay moveEraserToViewPoint:CGPointMake(320, 100)];
    [overlay endEraser];
    check(saved(overlay).count == 1 && ![saved(overlay)[0][@"id"] isEqualToString:trimOrigId], @"end trim produces 1 shortened fragment");
    check([saved(overlay)[0][@"points"][1][@"x"] doubleValue] < trimOrigEndX, @"end trim shortens stroke endpoint");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:trimOrigId], @"undo restores full untrimmed stroke");

    // Multi-stroke single-drag: split line 0, leave line 1 untouched, erase dot 2; single undo restores pre-existing order.
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 100) page:page];
    [overlay endInk];
    [overlay beginInkAtViewPoint:CGPointMake(100, 180) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(120, 180) page:page];
    [overlay endInk];
    [overlay beginInkAtViewPoint:CGPointMake(200, 260) page:page];
    [overlay endInk]; // single-point dot
    NSArray *idsBefore = @[saved(overlay)[0][@"id"], saved(overlay)[1][@"id"], saved(overlay)[2][@"id"]];
    // Reset session history so these behave as pre-existing saved strokes.
    [overlay setAnnotationMode:NO tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [events removeAllObjects];
    // Drag down at x=200 from y=100 to y=260: splits stroke 0 into 2, skips stroke 1 on the left, deletes dot stroke 2.
    [overlay beginEraserAtViewPoint:CGPointMake(200, 100)];
    [overlay moveEraserToViewPoint:CGPointMake(200, 260)];
    [overlay endEraser];
    NSArray *afterMulti = saved(overlay);
    check(afterMulti.count == 3 && [afterMulti[2][@"id"] isEqualToString:idsBefore[1]], @"multi-stroke drag splits hit line, deletes dot, preserves untouched stroke");
    check([events containsObject:@"eraseEnd|2"], @"multi-stroke drag reports exact count of affected strokes");
    check([events containsObject:@"annotationUndoStateChanged|true"], @"erasing pre-existing strokes enables undo");
    [overlay undoLastInkStroke];
    check(saved(overlay).count == 3, @"single undo reverses split and deletion from one eraser drag");
    check([saved(overlay)[0][@"id"] isEqualToString:idsBefore[0]] &&
          [saved(overlay)[1][@"id"] isEqualToString:idsBefore[1]] &&
          [saved(overlay)[2][@"id"] isEqualToString:idsBefore[2]], @"restored strokes preserve original IDs and order");
    check([events.lastObject isEqualToString:@"annotationUndoStateChanged|false"], @"undo stack empty after restoring pre-existing erase");

    // Configurable eraser radius + thick stroke half-width edge hit.
    [overlay deleteAllAnnotations];
    [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
    [overlay setInkDefaultsColor:@"#E53935" thickness:24.0f];
    [overlay beginInkAtViewPoint:CGPointMake(100, 200) page:page];
    [overlay appendInkPointAtViewPoint:CGPointMake(300, 200) page:page];
    [overlay endInk];
    NSString *thickId = saved(overlay)[0][@"id"];
    [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
    [overlay setEraserRadius:10.0f]; // threshold = 10 + 12 = 22
    [overlay beginEraserAtViewPoint:CGPointMake(200, 226)]; // dist = 26 > 22
    [overlay endEraser];
    check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:thickId], @"small eraser radius misses outside stroke edge");
    [overlay setEraserRadius:20.0f]; // threshold = 20 + 12 = 32
    [overlay beginEraserAtViewPoint:CGPointMake(200, 226)]; // dist = 26 <= 32
    [overlay endEraser];
    check(saved(overlay).count == 2, @"larger eraser radius cuts thick stroke edge into 2 pieces");

    // Disabling mode/editable or switching tool mid-erase cancels pending cuts and rejects late callbacks.
    for (NSString *restriction in @[@"mode", @"editable", @"tool"]) {
        [overlay deleteAllAnnotations];
        [overlay setAnnotationMode:YES tool:@"ink" editable:YES idMode:@"auto"];
        [overlay beginInkAtViewPoint:CGPointMake(100, 100) page:page];
        [overlay appendInkPointAtViewPoint:CGPointMake(300, 100) page:page];
        [overlay endInk];
        NSString *guardId = saved(overlay)[0][@"id"];
        [overlay setAnnotationMode:YES tool:@"eraser" editable:YES idMode:@"auto"];
        [overlay beginEraserAtViewPoint:CGPointMake(200, 100)];
        [overlay setAnnotationMode:![restriction isEqual:@"mode"]
                             tool:[restriction isEqual:@"tool"] ? @"ink" : @"eraser"
                         editable:![restriction isEqual:@"editable"] idMode:@"auto"];
        [events removeAllObjects];
        [overlay moveEraserToViewPoint:CGPointMake(220, 100)];
        [overlay endEraser];
        check(saved(overlay).count == 1 && [saved(overlay)[0][@"id"] isEqualToString:guardId], @"disabling eraser cancels pending erase and rejects late callbacks");
        check([events filteredArrayUsingPredicate:[NSPredicate predicateWithFormat:@"SELF BEGINSWITH 'eraseEnd'"]].count == 0, @"late eraser callbacks emit no eraseEnd");
    }

    NSLog(@"PASS: %d native Ink checks", checks);
} return 0; }

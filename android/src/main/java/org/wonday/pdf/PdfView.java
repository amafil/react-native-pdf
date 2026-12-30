/**
 * Copyright (c) 2017-present, Wonday (@wonday.org)
 * All rights reserved.
 *
 * This source code is licensed under the MIT-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

package org.wonday.pdf;

import java.io.File;
import java.io.IOException;

import android.content.ContentResolver;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.SizeF;
import android.util.SparseArray;
import android.view.Choreographer;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.util.Log;
import android.net.Uri;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.text.TextUtils;
import android.widget.FrameLayout;

import io.legere.pdfiumandroid.util.Config;
import io.legere.pdfiumandroid.util.ConfigKt;
import io.legere.pdfiumandroid.util.AlreadyClosedBehavior;
import io.legere.pdfiumandroid.DefaultLogger;

import com.facebook.react.uimanager.ThemedReactContext;
import com.facebook.react.uimanager.UIManagerHelper;
import com.github.barteksc.pdfviewer.PDFView;
import com.github.barteksc.pdfviewer.RNPdfAutoScroll;
import com.github.barteksc.pdfviewer.listener.OnPageChangeListener;
import com.github.barteksc.pdfviewer.listener.OnLoadCompleteListener;
import com.github.barteksc.pdfviewer.listener.OnErrorListener;
import com.github.barteksc.pdfviewer.listener.OnTapListener;
import com.github.barteksc.pdfviewer.listener.OnDrawListener;
import com.github.barteksc.pdfviewer.listener.OnPageScrollListener;
import com.github.barteksc.pdfviewer.util.FitPolicy;
import com.github.barteksc.pdfviewer.util.Constants;
import com.github.barteksc.pdfviewer.link.LinkHandler;
import com.github.barteksc.pdfviewer.model.LinkTapEvent;

import com.facebook.react.bridge.ReactContext;
import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.bridge.ReactContext;
import com.facebook.react.uimanager.UIManagerModule;
import com.facebook.react.uimanager.events.EventDispatcher;
import com.facebook.react.uimanager.events.Event;
import com.facebook.react.uimanager.events.RCTEventEmitter;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static java.lang.String.format;

import java.io.FileNotFoundException;
import java.io.InputStream;

import com.google.gson.Gson;

import org.wonday.pdf.events.TopChangeEvent;

public class PdfView extends PDFView implements OnPageChangeListener,OnLoadCompleteListener,OnErrorListener,OnTapListener,OnDrawListener,OnPageScrollListener, LinkHandler {
    private int page = 1;               // start from 1
    private boolean horizontal = false;
    private float scale = 1;
    private float minScale = 1;
    private float maxScale = 3;
    private String path;
    private int spacing = 10;
    private String password = "";
    private boolean enableAntialiasing = true;
    private boolean enableAnnotationRendering = true;
    private boolean enableDoubleTapZoom = true;
    private String annotations;
    private boolean annotationMode = false;
    private String annotationTool = "select";
    private boolean annotationEditable = true;
    private String annotationIdMode = "auto";
    private String annotationInkColor = "#111111";
    private float annotationInkThickness = 2f;
    private float annotationEraserRadius = 16f;
    private AnnotationOverlayView annotationOverlayView;

    private boolean enablePaging = false;
    private boolean autoSpacing = false;
    private boolean pageFling = false;
    private boolean pageSnap = false;
    private FitPolicy fitPolicy = FitPolicy.WIDTH;
    private boolean singlePage = false;
    private boolean scrollEnabled = true;
    private boolean enableRTL = false;
    private View.OnTouchListener dragPinchTouchListener;

    private float originalWidth = 0;
    private float lastPageWidth = 0;
    private float lastPageHeight = 0;
    private final SparseArray<PageRenderInfo> pageRenderInfoByIndex = new SparseArray<>();
    private final Matrix pageRenderMatrix = new Matrix();
    private final float[] pageRenderMatrixValues = new float[9];

    // Viewport snapshot taken in onDetachedFromWindow so the reload triggered by
    // onAttachedToWindow can restore zoom and scroll offset (restorePath doubles
    // as the "snapshot valid" flag and guards against the source changing between
    // detach and re-attach).
    private String restorePath = null;
    private float restoreZoom = 1;
    private float restoreXOffset = 0;
    private float restoreYOffset = 0;

    // used to store the parameters for `super.onSizeChanged`
    private int oldW = 0;
    private int oldH = 0;

    // Autoscroll
    private Choreographer.FrameCallback autoScrollFrameCallback;
    private Runnable autoScrollResumeRunnable;
    private Handler autoScrollResumeHandler;
    private boolean isAutoScrolling = false;
    private boolean isUserTouching = false;
    private float autoScrollPixels = 15f;   // pixels per second
    private long autoScrollResumeDelay = 3000L;
    private long lastFrameTimeNanos = 0;
    private float accumulatedScrollOffset = 0f; // float accumulator – avoids re-reading the rendering-quantised offset

    private static final class PageRenderInfo {
        final float left;
        final float top;
        final float width;
        final float height;

        PageRenderInfo(float left, float top, float width, float height) {
            this.left = left;
            this.top = top;
            this.width = width;
            this.height = height;
        }
    }

    @Override
    public void setOnTouchListener(View.OnTouchListener l) {
        dragPinchTouchListener = l;
        super.setOnTouchListener(l);
    }

    public boolean dispatchToParentTouchListener(MotionEvent event) {
        return dragPinchTouchListener != null && dragPinchTouchListener.onTouch(this, event);
    }

    public PdfView(Context context, AttributeSet set){
        super(context, set);
        ConfigKt.setPdfiumConfig(new Config(new DefaultLogger(), AlreadyClosedBehavior.IGNORE));
        setFocusable(true);
        setFocusableInTouchMode(true);
        autoScrollResumeHandler = new Handler(Looper.getMainLooper());
        annotationOverlayView = new AnnotationOverlayView(context);
        addView(annotationOverlayView, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        bringChildToFront(annotationOverlayView);
        updateAnnotationOverlayConfig();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            requestFocus();
            isUserTouching = true;
            if (isAutoScrolling && autoScrollFrameCallback != null) {
                Choreographer.getInstance().removeFrameCallback(autoScrollFrameCallback);
                autoScrollResumeHandler.removeCallbacks(autoScrollResumeRunnable);
                lastFrameTimeNanos = 0;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            isUserTouching = false;
            if (isAutoScrolling) {
                scheduleAutoScrollResume();
            }
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            String direction = getPageTurnDirectionForKeyCode(event.getKeyCode());
            if (direction != null) {
                if (event.getRepeatCount() == 0) {
                    handleHardwarePageTurn(direction, "hardware");
                }
                return true;
            }
        }

        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onPageChanged(int page, int numberOfPages) {
        // pdf lib page start from 0, convert it to our page (start from 1)
        page = page+1;
        this.page = page;
        showLog(format("%s %s / %s", path, page, numberOfPages));

        WritableMap event = Arguments.createMap();
        event.putString("message", "pageChanged|"+page+"|"+numberOfPages);

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            new Handler(Looper.getMainLooper()).postDelayed(() -> dispatcher.dispatchEvent(tce), 10);
        }

        if (annotationOverlayView != null) {
            annotationOverlayView.invalidate();
        }

//        ReactContext reactContext = (ReactContext)this.getContext();
//        reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//            this.getId(),
//            "topChange",
//            event
//         );
    }

    // In some cases Yoga (I think) will measure the view only along one axis first, resulting in
    // onSizeChanged being called with either w or h set to zero. This in turn starts the rendering
    // of the pdf under the hood with one dimension being set to zero and the follow-up call to
    // onSizeChanged with the correct dimensions doesn't have any effect on the already started process.
    // The offending class is DecodingAsyncTask, which tries to get width and height of the pdfView
    // in the constructor, and is created as soon as the measurement is complete, which in some cases
    // may be incomplete as described above.
    // By delaying calling super.onSizeChanged until the size in both dimensions is correct we are able
    // to prevent this from happening.
    //
    // I'm not sure whether the second condition is necessary, but without it, it would be impossible
    // to set the dimensions to zero after first measurement.
    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        if ((w > 0 && h > 0) || this.oldW > 0 || this.oldH > 0) {
            super.onSizeChanged(w, h, this.oldW, this.oldH);
            this.oldW = w;
            this.oldH = h;
        }
    }

    @Override
    public void loadComplete(int numberOfPages) {
        SizeF pageSize = getPageSize(0);
        float width = pageSize.getWidth();
        float height = pageSize.getHeight();

        this.zoomTo(this.scale);

        // Restore the viewport saved in onDetachedFromWindow. The base class jumps
        // to defaultPage right after this callback returns, so the restore must be
        // posted to run after that jump or it would be overwritten.
        if (this.restorePath != null && this.restorePath.equals(this.path)) {
            final float zoom = this.restoreZoom;
            final float xOffset = this.restoreXOffset;
            final float yOffset = this.restoreYOffset;
            this.restorePath = null;
            this.post(() -> {
                this.zoomTo(zoom);
                this.moveTo(xOffset, yOffset);
                this.loadPages();
            });
        }

        WritableMap event = Arguments.createMap();

        //create a new json Object for the TableOfContents
        Gson gson = new Gson();
        event.putString("message", "loadComplete|"+numberOfPages+"|"+width+"|"+height+"|"+gson.toJson(this.getTableOfContents()));

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }
        //        ReactContext reactContext = (ReactContext)this.getContext();
//        reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//            this.getId(),
//            "topChange",
//            event
//         );

        //Log.e("ReactNative", gson.toJson(this.getTableOfContents()));

    }

    @Override
    public void onError(Throwable t){
        WritableMap event = Arguments.createMap();
        if (t.getMessage().contains("Password required or incorrect password")) {
            event.putString("message", "error|Password required or incorrect password.");
        } else {
            event.putString("message", "error|"+t.getMessage());
        }

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }

//        ReactContext reactContext = (ReactContext)this.getContext();
//        reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//            this.getId(),
//            "topChange",
//            event
//         );
    }

    private void notifyOnChangeWithMessage(String message) {
        WritableMap event = Arguments.createMap();
        event.putString("message", message);

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }
    }

    @Override
    public void onPageScrolled(int page, float positionOffset){

        // maybe change by other instance, restore zoom setting
        Constants.Pinch.MINIMUM_ZOOM = this.minScale;
        Constants.Pinch.MAXIMUM_ZOOM = this.maxScale;

        if (annotationOverlayView != null) {
            annotationOverlayView.invalidate();
        }

    }

    @Override
    public boolean onTap(MotionEvent e){

        // maybe change by other instance, restore zoom setting
        //Constants.Pinch.MINIMUM_ZOOM = this.minScale;
        //Constants.Pinch.MAXIMUM_ZOOM = this.maxScale;

        WritableMap event = Arguments.createMap();
        event.putString("message", "pageSingleTap|"+page+"|"+e.getX()+"|"+e.getY());

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }
//        ReactContext reactContext = (ReactContext)this.getContext();
//        reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//            this.getId(),
//            "topChange",
//            event
//         );

        // process as tap
         return true;

    }

    @Override
    public void onLayerDrawn(Canvas canvas, float pageWidth, float pageHeight, int displayedPage){
        if (originalWidth == 0) {
            originalWidth = pageWidth;
        }

        canvas.getMatrix(pageRenderMatrix);
        pageRenderMatrix.getValues(pageRenderMatrixValues);
        pageRenderInfoByIndex.put(displayedPage, new PageRenderInfo(
            pageRenderMatrixValues[Matrix.MTRANS_X] - getCurrentXOffset(),
            pageRenderMatrixValues[Matrix.MTRANS_Y] - getCurrentYOffset(),
            pageWidth,
            pageHeight
        ));

        if (lastPageWidth>0 && lastPageHeight>0 && (pageWidth!=lastPageWidth || pageHeight!=lastPageHeight)) {
            // maybe change by other instance, restore zoom setting
            Constants.Pinch.MINIMUM_ZOOM = this.minScale;
            Constants.Pinch.MAXIMUM_ZOOM = this.maxScale;

            WritableMap event = Arguments.createMap();
            event.putString("message", "scaleChanged|"+(pageWidth/originalWidth));
            ThemedReactContext context = (ThemedReactContext) getContext();
            EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
            int surfaceId = UIManagerHelper.getSurfaceId(this);

            TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

            if (dispatcher != null) {
                dispatcher.dispatchEvent(tce);
            }
//            ReactContext reactContext = (ReactContext)this.getContext();
//            reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//                this.getId(),
//                "topChange",
//                event
//             );
        }

        lastPageWidth = pageWidth;
        lastPageHeight = pageHeight;

        if (annotationOverlayView != null) {
            annotationOverlayView.invalidate();
        }
    }

    private void clearPageRenderInfo() {
        pageRenderInfoByIndex.clear();
        originalWidth = 0;
        lastPageWidth = 0;
        lastPageHeight = 0;
    }

    private PageRenderInfo getPageRenderInfo(int pageIndex) {
        PageRenderInfo pageRenderInfo = pageRenderInfoByIndex.get(pageIndex);
        if (pageRenderInfo != null) {
            return new PageRenderInfo(
                pageRenderInfo.left + getCurrentXOffset(),
                pageRenderInfo.top + getCurrentYOffset(),
                pageRenderInfo.width,
                pageRenderInfo.height
            );
        }

        SizeF pageSize = getPageSize(pageIndex);
        if (pageSize == null) {
            return null;
        }

        float zoom = getZoom();
        float scaledPageWidth = pageSize.getWidth() * zoom;
        float scaledPageHeight = pageSize.getHeight() * zoom;
        float horizontalMargin = Math.max(0f, (getWidth() - scaledPageWidth) / 2f);
        float pageTop = getFallbackPageTop(pageIndex, zoom) + getCurrentYOffset();
        return new PageRenderInfo(horizontalMargin, pageTop, scaledPageWidth, scaledPageHeight);
    }

    private float getFallbackPageTop(int pageIndex, float zoom) {
        float pageTop = 0f;
        for (int i = 0; i < pageIndex; i++) {
            SizeF previousPageSize = getPageSize(i);
            if (previousPageSize == null) {
                continue;
            }

            pageTop += previousPageSize.getHeight() * zoom;
            pageTop += spacing * zoom;
        }

        return pageTop;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        if (this.isRecycled())
            this.drawPdf();
    }

    // The base PDFView recycles the document (zoom, offset, render state) whenever
    // the view leaves the window — e.g. while another screen is stacked over this
    // one on Android. Snapshot the viewport before that happens; loadComplete
    // restores it after the re-attach reload.
    @Override
    protected void onDetachedFromWindow() {
        if (!this.isRecycled() && this.path != null) {
            this.restorePath = this.path;
            this.restoreZoom = this.getZoom();
            this.restoreXOffset = this.getCurrentXOffset();
            this.restoreYOffset = this.getCurrentYOffset();
        }
        super.onDetachedFromWindow();
    }

    private int getPdfPageCount(File pdfFile) throws IOException {
        ParcelFileDescriptor fileDescriptor =
                ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(fileDescriptor);
        int pageCount = renderer.getPageCount();
        renderer.close();
        fileDescriptor.close();
        return pageCount;
    }

    public void drawPdf() {
        showLog(format("drawPdf path:%s %s", this.path, this.page));
        clearPageRenderInfo();

        if (this.path != null){

            // set scale
            this.setMinZoom(this.minScale);
            this.setMaxZoom(this.maxScale);
            this.setMidZoom((this.maxScale+this.minScale)/2);
            Constants.Pinch.MINIMUM_ZOOM = this.minScale;
            Constants.Pinch.MAXIMUM_ZOOM = this.maxScale;

            Configurator configurator;

            if (this.path.startsWith("content://")) {
                ContentResolver contentResolver = getContext().getContentResolver();
                InputStream inputStream = null;
                Uri uri = Uri.parse(this.path);
                try {
                    inputStream = contentResolver.openInputStream(uri);
                } catch (FileNotFoundException e) {
                    throw new RuntimeException(e.getMessage());
                }
                configurator = this.fromStream(inputStream);
            } else {
                configurator = this.fromUri(getURI(this.path));
            }

            configurator.defaultPage(this.page-1)
                .swipeHorizontal(this.horizontal)
                .onPageChange(this)
                .onLoad(this)
                .onError(this)
                .onDraw(this)
                .onPageScroll(this)
                .spacing(this.spacing)
                .password(this.password)
                .enableAntialiasing(this.enableAntialiasing)
                .pageFitPolicy(this.fitPolicy)
                .pageSnap(this.pageSnap)
                .autoSpacing(this.autoSpacing)
                .pageFling(this.pageFling)
                .enableSwipe(!this.singlePage && this.scrollEnabled)
                .enableDoubletap(!this.singlePage && this.enableDoubleTapZoom)
                .enableAnnotationRendering(this.enableAnnotationRendering)
                .linkHandler(this)
            ;

            if (enableRTL) {
                try {
                    int pageCount = getPdfPageCount(new File(this.path));
                    int[] reversedPages = new int[pageCount];
                    for (int i=0; i<pageCount; i++) {
                        reversedPages[i] = pageCount-1 - i;
                    }
                    configurator.pages(reversedPages);
                    if(this.page != 1){
                        this.page = pageCount;
                    }
                } catch (IOException e) {
                    Log.e("error", "error while reading PDF", e);
                }
            }

            if (this.singlePage) {
                configurator.pages(this.page-1);
                setTouchesEnabled(false);
            } else {
                configurator.onTap(this);
            }

            configurator.load();
            updateAnnotationOverlayConfig();
            if (annotationOverlayView != null) {
                annotationOverlayView.invalidate();
            }
        }
    }

    public void setEnableDoubleTapZoom(boolean enableDoubleTapZoom) {
        this.enableDoubleTapZoom = enableDoubleTapZoom;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotations(String annotations) {
        this.annotations = annotations;
        if (annotationOverlayView != null) {
            annotationOverlayView.replaceAnnotations(annotations);
        }
    }

    public void setAnnotationMode(boolean annotationMode) {
        this.annotationMode = annotationMode;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationTool(String annotationTool) {
        this.annotationTool = annotationTool;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationEditable(boolean annotationEditable) {
        this.annotationEditable = annotationEditable;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationIdMode(String annotationIdMode) {
        this.annotationIdMode = annotationIdMode;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationInkColor(String annotationInkColor) {
        this.annotationInkColor = TextUtils.isEmpty(annotationInkColor) ? "#111111" : annotationInkColor;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationInkThickness(float annotationInkThickness) {
        this.annotationInkThickness = annotationInkThickness > 0f ? annotationInkThickness : 2f;
        updateAnnotationOverlayConfig();
    }

    public void setAnnotationEraserRadius(float annotationEraserRadius) {
        this.annotationEraserRadius = annotationEraserRadius > 0f ? annotationEraserRadius : 16f;
        updateAnnotationOverlayConfig();
    }

    public void cleanup() {
        stopAutoScroll();
        if (!this.isRecycled()) {
            this.recycle();
        }
    }

    public void setPath(String path) {
        if (!TextUtils.equals(this.path, path) && annotationOverlayView != null) { annotationOverlayView.resetInkHistory(); }
        this.path = path;
    }

    // page start from 1
    public void setPage(int page) {
        this.page = Math.max(page, 1);
        this.handlePage(this.page - 1);
    }

    public boolean handleHardwarePageTurn(String direction, String source) {
        if (annotationMode) {
            return false;
        }

        int pageCount = getPageCount();
        if (pageCount <= 0) {
            return false;
        }

        int currentPage = Math.max(1, this.page);
        int nextPage = "next".equals(direction)
            ? Math.min(pageCount, currentPage + 1)
            : Math.max(1, currentPage - 1);

        if (nextPage == currentPage) {
            return false;
        }

        if (isAutoScrolling) {
            stopAutoScroll();
        }

        setPage(nextPage);
        dispatchPageTurnEvent(direction, nextPage, pageCount, source);
        return true;
    }

    public void setEnableRTL(boolean enableRTL) {
        this.enableRTL = enableRTL;
        updateAnnotationOverlayConfig();
    }

    public void setScale(float scale) {
        this.scale = scale;
        if (!this.isRecycled()) {
            this.zoomTo(this.scale);
        }
    }

    public void setMinScale(float minScale) {
        this.minScale = minScale;
    }

    public void setMaxScale(float maxScale) {
        this.maxScale = maxScale;
    }

    public void setHorizontal(boolean horizontal) {
        this.horizontal = horizontal;
        updateAnnotationOverlayConfig();
    }

    public void setScrollEnabled(boolean scrollEnabled) {
        this.scrollEnabled = scrollEnabled;
    }

    public void setSpacing(int spacing) {
        this.spacing = spacing;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public void setEnableAntialiasing(boolean enableAntialiasing) {
        this.enableAntialiasing = enableAntialiasing;
    }

    public void setEnableAnnotationRendering(boolean enableAnnotationRendering) {
        this.enableAnnotationRendering = enableAnnotationRendering;
    }

    public void setEnablePaging(boolean enablePaging) {
        this.enablePaging = enablePaging;
        if (this.enablePaging) {
            this.autoSpacing = true;
            this.pageFling = true;
            this.pageSnap = true;
        } else {
            this.autoSpacing = false;
            this.pageFling = false;
            this.pageSnap = false;
        }
        updateAnnotationOverlayConfig();
    }

    public void setFitPolicy(int fitPolicy) {
        switch(fitPolicy){
            case 0:
                this.fitPolicy = FitPolicy.WIDTH;
                break;
            case 1:
                this.fitPolicy = FitPolicy.HEIGHT;
                break;
            case 2:
            default:
            {
                this.fitPolicy = FitPolicy.BOTH;
                break;
            }
        }

    }

    public void setSinglePage(boolean singlePage) {
        this.singlePage = singlePage;
        updateAnnotationOverlayConfig();
    }

    private boolean isAnnotationEditingSupported() {
        return !this.horizontal && !this.enablePaging && !this.enableRTL && !this.singlePage;
    }

    private void updateAnnotationOverlayConfig() {
        if (annotationOverlayView != null) {
            annotationOverlayView.setConfiguration(
                this.annotationMode,
                this.annotationTool,
                this.annotationEditable,
                this.annotationIdMode,
                isAnnotationEditingSupported(),
                this.annotationInkColor,
                this.annotationInkThickness,
                this.annotationEraserRadius
            );
        }
    }

    private class AnnotationOverlayView extends FrameLayout {
        private final java.util.ArrayList<JSONObject> draftAnnotations = new java.util.ArrayList<>();
        private JSONObject activeInkAnnotation;
        private final java.util.ArrayList<UndoEntry> undoHistory = new java.util.ArrayList<>();
        private boolean inkReachedPageBoundary;
        private boolean isErasing = false;
        private boolean eraserDidModify = false;
        private float eraserLastX = 0f;
        private float eraserLastY = 0f;
        private float eraserCurrentX = 0f;
        private float eraserCurrentY = 0f;
        private java.util.ArrayList<JSONObject> eraserWorkingAnnotations = null;
        private boolean navigationGesture;

        private String selectedAnnotationId;
        private JSONObject activeSelectionAnnotation;
        private String activeSelectionHandle = "body";
        private String activeSelectionMode = "none";
        private RectF activeSelectionStartBounds;
        private JSONArray activeSelectionStartPoints;
        private int activeSelectionPageIndex = -1;
        private float activeSelectionDownX;
        private float activeSelectionDownY;
        private boolean activeSelectionHasMoved;
        private final float touchSlop;
        private boolean annotationModeEnabled = false;
        private String tool = "select";
        private boolean editable = true;
        private String idMode = "auto";
        private boolean supported = true;
        private String inkColor = "#111111";
        private float inkThickness = 2f;
        private float eraserRadiusDp = 16f;

        private final class RemovedAnnotation {
            final int index;
            final JSONObject annotation;

            RemovedAnnotation(int index, JSONObject annotation) {
                this.index = index;
                this.annotation = annotation;
            }
        }

        private final class UndoEntry {
            final String kind;
            final String annotationId;
            final java.util.ArrayList<RemovedAnnotation> removedItems;
            final java.util.ArrayList<String> addedIds;

            UndoEntry(String kind, String annotationId, java.util.ArrayList<RemovedAnnotation> removedItems, java.util.ArrayList<String> addedIds) {
                this.kind = kind;
                this.annotationId = annotationId;
                this.removedItems = removedItems;
                this.addedIds = addedIds;
            }
        }

        AnnotationOverlayView(Context context) {
            super(context);
            setWillNotDraw(false);
            setBackgroundColor(Color.TRANSPARENT);
            setClickable(true);
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        void setConfiguration(boolean annotationMode, String annotationTool, boolean annotationEditable, String annotationIdMode, boolean annotationEditingSupported, String annotationInkColor, float annotationInkThickness, float annotationEraserRadius) {
            String normalizedTool = "select";
            if ("ink".equals(annotationTool)) {
                normalizedTool = "ink";
            } else if ("eraser".equals(annotationTool)) {
                normalizedTool = "eraser";
            }
            if (annotationModeEnabled != annotationMode) { resetInkHistory(); }
            if (!annotationMode || !annotationEditable || !annotationEditingSupported || !TextUtils.equals(tool, normalizedTool)) {
                cancelInk();
                cancelEraser();
            }
            if (!"select".equals(normalizedTool)) {
                selectedAnnotationId = null;
                clearSelectionInteraction();
            }
            annotationModeEnabled = annotationMode;
            tool = normalizedTool;
            editable = annotationEditable;
            idMode = annotationIdMode == null ? "auto" : annotationIdMode;
            supported = annotationEditingSupported;
            inkColor = TextUtils.isEmpty(annotationInkColor) ? "#111111" : annotationInkColor;
            inkThickness = annotationInkThickness > 0f ? annotationInkThickness : 2f;
            eraserRadiusDp = annotationEraserRadius > 0f ? annotationEraserRadius : 16f;

            if (!annotationModeEnabled || !editable || !supported) {
                clearSelectionInteraction();
            }

            invalidate();
        }

        void deleteSelectedAnnotation() {
            JSONObject selectedAnnotation = getSelectedAnnotation();
            if (selectedAnnotation != null) {
                deleteAnnotation(selectedAnnotation);
            }
        }

        void deleteAllAnnotations() {

            resetInkHistory();
            draftAnnotations.clear();
            selectedAnnotationId = null;
            clearSelectionInteraction();
            invalidate();
        }

        void replaceAnnotations(String json) {
            java.util.ArrayList<JSONObject> incoming = new java.util.ArrayList<>();
            if (TextUtils.isEmpty(json)) { json = "[]"; }

            try {
                JSONArray annotationsArray;
                try {
                    JSONObject document = new JSONObject(json);
                    annotationsArray = document.optJSONArray("annotations");
                } catch (JSONException objectError) {
                    annotationsArray = null;
                }

                if (annotationsArray == null) {
                    annotationsArray = new JSONArray(json);
                }

                for (int i = 0; i < annotationsArray.length(); i++) {
                    JSONObject source = annotationsArray.optJSONObject(i);
                    if (source == null || !"ink".equals(source.optString("type"))) {
                        continue;
                    }

                    JSONObject annotation = new JSONObject(source.toString());
                    if (!annotation.has("id")) {
                        annotation.put("id", nextLocalAnnotationId());
                    }
                    if (!annotation.has("page")) {
                        annotation.put("page", 1);
                    }
                    incoming.add(annotation);
                }
            } catch (JSONException ignored) {
            }

            // JSONObject.toString() key order is not stable across the JS round trip.
            if (jsonEqual(new JSONArray(draftAnnotations), new JSONArray(incoming))) { return; }
            resetInkHistory();
            clearSelectionInteraction();
            selectedAnnotationId = null;
            draftAnnotations.clear();
            draftAnnotations.addAll(incoming);
            invalidate();
        }

        private boolean jsonEqual(Object left, Object right) {
            if (left instanceof JSONObject && right instanceof JSONObject) {
                JSONObject a = (JSONObject) left, b = (JSONObject) right;
                if (a.length() != b.length()) { return false; }
                java.util.Iterator<String> keys = a.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (!b.has(key) || !jsonEqual(a.opt(key), b.opt(key))) { return false; }
                }
                return true;
            }
            if (left instanceof JSONArray && right instanceof JSONArray) {
                JSONArray a = (JSONArray) left, b = (JSONArray) right;
                if (a.length() != b.length()) { return false; }
                for (int i = 0; i < a.length(); i++) {
                    if (!jsonEqual(a.opt(i), b.opt(i))) { return false; }
                }
                return true;
            }
            if (left instanceof Number && right instanceof Number) {
                return Double.compare(((Number) left).doubleValue(), ((Number) right).doubleValue()) == 0;
            }
            return left == null ? right == null : left.equals(right);
        }

        String serializeDocument() {
            JSONObject document = new JSONObject();
            try {
                document.put("editable", editable);
                document.put("idMode", idMode);
                document.put("annotations", new JSONArray(draftAnnotations));
                return document.toString();
            } catch (JSONException e) {
                return "{}";
            }
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            return annotationModeEnabled && editable && supported;
        }

        private boolean dispatchToParentPdfView(MotionEvent event) {
            return PdfView.this.dispatchToParentTouchListener(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (!annotationModeEnabled || !editable || !supported) {
                return false;
            }

            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) { navigationGesture = false; }
            if (event.getPointerCount() > 1 && !navigationGesture) {
                cancelInk();
                cancelEraser();
                clearSelectionInteraction();
                navigationGesture = true;
                // The PDF listener did not receive the drawing DOWN. Seed its detectors
                // with the first pointer at the handoff position, then forward POINTER_DOWN.
                MotionEvent down = MotionEvent.obtain(event.getEventTime(), event.getEventTime(),
                    MotionEvent.ACTION_DOWN, event.getX(0), event.getY(0), event.getMetaState());
                dispatchToParentPdfView(down);
                down.recycle();
            }
            if (navigationGesture) {
                dispatchToParentPdfView(event);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { navigationGesture = false; }
                return true;
            }

            String currentTool = tool == null ? "select" : tool;
            if ("select".equals(currentTool)) {
                return handleSelectTouch(event);
            }

            if ("ink".equals(currentTool)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    AnnotationHit hit = hitTest(event.getX(), event.getY());
                    if (hit == null) {
                        return false;
                    }
                    beginInk(hit, event.getX(), event.getY());
                    return true;
                } else if (action == MotionEvent.ACTION_MOVE) {
                    AnnotationHit hit = hitTest(event.getX(), event.getY());
                    appendInkPoint(hit, event.getX(), event.getY());
                    return true;
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    cancelInk();
                    return true;
                } else if (action == MotionEvent.ACTION_UP) {
                    endInk();
                    return true;
                }

            }

            if ("eraser".equals(currentTool)) {
                if (action == MotionEvent.ACTION_DOWN) {
                    beginEraser(event.getX(), event.getY());
                    return true;
                } else if (action == MotionEvent.ACTION_MOVE) {
                    moveEraser(event.getX(), event.getY());
                    return true;
                } else if (action == MotionEvent.ACTION_CANCEL) {
                    cancelEraser();
                    return true;
                } else if (action == MotionEvent.ACTION_UP) {
                    endEraser();
                    return true;
                }
            }

            return false;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);

            if (PdfView.this.getPageCount() <= 0) {
                return;
            }

            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

            java.util.ArrayList<JSONObject> baseAnnotations = (isErasing && eraserWorkingAnnotations != null)
                ? eraserWorkingAnnotations
                : draftAnnotations;
            java.util.ArrayList<JSONObject> visible = new java.util.ArrayList<>(baseAnnotations);
            if (activeInkAnnotation != null) { visible.add(activeInkAnnotation); }
            for (JSONObject annotation : visible) {
                int pageIndex = annotation.optInt("page", 1) - 1;
                if (pageIndex < 0 || pageIndex >= PdfView.this.getPageCount()) {
                    continue;
                }

                String type = annotation.optString("type", "");
                RectF rect = viewRectForAnnotation(annotation, pageIndex);
                if (rect == null && !"ink".equals(type)) {
                    continue;
                }

                if ("ink".equals(type)) {
                    JSONArray points = annotation.optJSONArray("points");
                    if (points == null || points.length() == 0) {
                        continue;
                    }

                    int color = annotationColor(annotation, Color.BLACK);

                    if (points.length() == 1) {
                        JSONObject point = points.optJSONObject(0);
                        if (point != null) {
                            float pageX = (float) point.optDouble("x", 0f);
                            float pageY = (float) point.optDouble("y", 0f);
                            PointF viewPoint = viewPointForNormalizedPoint(pageIndex, pageX, pageY);
                            float radius = Math.max(1f, (float) styleFor(annotation).optDouble("thickness", 2.0)) / 2f;
                            Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                            dotPaint.setStyle(Paint.Style.FILL);
                            dotPaint.setColor(color);
                            canvas.drawCircle(viewPoint.x, viewPoint.y, radius, dotPaint);
                        }
                        continue;
                    }

                    Path path = new Path();
                    boolean first = true;
                    for (int i = 0; i < points.length(); i++) {
                        JSONObject point = points.optJSONObject(i);
                        if (point == null) {
                            continue;
                        }

                        float pageX = (float) point.optDouble("x", 0f);
                        float pageY = (float) point.optDouble("y", 0f);
                        PointF viewPoint = viewPointForNormalizedPoint(pageIndex, pageX, pageY);
                        if (first) {
                            path.moveTo(viewPoint.x, viewPoint.y);
                            first = false;
                        } else {
                            path.lineTo(viewPoint.x, viewPoint.y);
                        }
                    }

                    strokePaint.setStyle(Paint.Style.STROKE);
                    strokePaint.setStrokeJoin(Paint.Join.ROUND);
                    strokePaint.setStrokeCap(Paint.Cap.ROUND);
                    strokePaint.setStrokeWidth(Math.max(1f, (float) styleFor(annotation).optDouble("thickness", 2.0)));
                    strokePaint.setColor(color);
                    canvas.drawPath(path, strokePaint);

                }
            }

            drawSelectionDecorations(canvas);
            drawEraserCursor(canvas);
        }

        private boolean handleSelectTouch(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                clearSelectionInteraction();

                AnnotationSelectionHit hit = hitTestAnnotation(event.getX(), event.getY(), true);
                if (hit == null) {
                    return false;
                }

                selectAnnotation(hit.annotation);
                activeSelectionAnnotation = hit.annotation;
                activeSelectionHandle = hit.hitPart;
                activeSelectionMode = "resize".equals(hit.hitPart) ? "resize" : "move";
                activeSelectionPageIndex = hit.pageIndex;
                activeSelectionStartBounds = normalizedBoundsForAnnotation(hit.annotation);
                activeSelectionStartPoints = copyPointsForAnnotation(hit.annotation);
                activeSelectionDownX = event.getX();
                activeSelectionDownY = event.getY();
                activeSelectionHasMoved = false;

                return true;
            }

            if (activeSelectionAnnotation == null) {
                return false;
            }

            if (action == MotionEvent.ACTION_MOVE) {
                float deltaX = event.getX() - activeSelectionDownX;
                float deltaY = event.getY() - activeSelectionDownY;
                if (!activeSelectionHasMoved) {
                    if (Math.hypot(deltaX, deltaY) < touchSlop) {
                        return true;
                    }
                    activeSelectionHasMoved = true;
                }

                if ("move".equals(activeSelectionMode)) {
                    moveSelectedAnnotation(deltaX, deltaY);
                } else if ("resize".equals(activeSelectionMode)) {
                    resizeSelectedAnnotation(deltaX, deltaY);
                }
                return true;
            }

            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (!activeSelectionHasMoved && "body".equals(activeSelectionHandle)) {
                    // keep the annotation selected; tap selection is enough for now.
                }

                clearSelectionInteraction();
                return true;
            }

            return true;
        }

        private void drawSelectionDecorations(Canvas canvas) {
            if (!annotationModeEnabled || !editable || !supported || !"select".equals(tool)) {
                return;
            }

            JSONObject annotation = getSelectedAnnotation();
            if (annotation == null) {
                return;
            }

            int pageIndex = annotation.optInt("page", 1) - 1;
            if (pageIndex < 0 || pageIndex >= PdfView.this.getPageCount()) {
                return;
            }

            RectF rect = viewRectForAnnotation(annotation, pageIndex);
            if (rect == null) {
                return;
            }

            Paint outlinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            outlinePaint.setStyle(Paint.Style.STROKE);
            outlinePaint.setColor(Color.argb(220, 34, 68, 170));
            outlinePaint.setStrokeWidth(2f);

            Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setStyle(Paint.Style.FILL);

            canvas.drawRoundRect(rect, 4f, 4f, outlinePaint);

            if (annotationSupportsResize(annotation)) {
                RectF resizeHandle = resizeHandleRect(rect);
                fillPaint.setColor(Color.argb(235, 34, 68, 170));
                canvas.drawRoundRect(resizeHandle, 2f, 2f, fillPaint);
            }
        }

        private void drawEraserCursor(Canvas canvas) {
            if (!isErasing) {
                return;
            }

            float density = getDisplayDensity();
            float radiusPx = getEraserRadiusPx();

            Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(Color.argb(64, 255, 255, 255));
            canvas.drawCircle(eraserCurrentX, eraserCurrentY, radiusPx, fillPaint);

            Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            outerPaint.setStyle(Paint.Style.STROKE);
            outerPaint.setStrokeWidth(1.5f * density);
            outerPaint.setColor(Color.argb(140, 0, 0, 0));
            canvas.drawCircle(eraserCurrentX, eraserCurrentY, radiusPx, outerPaint);

            float innerRadius = radiusPx - (1.25f * density);
            if (innerRadius > 0f) {
                Paint innerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                innerPaint.setStyle(Paint.Style.STROKE);
                innerPaint.setStrokeWidth(1.0f * density);
                innerPaint.setColor(Color.argb(204, 255, 255, 255));
                canvas.drawCircle(eraserCurrentX, eraserCurrentY, innerRadius, innerPaint);
            }
        }

        private float getDisplayDensity() {
            return getResources() != null && getResources().getDisplayMetrics() != null
                ? Math.max(1f, getResources().getDisplayMetrics().density)
                : 1f;
        }

        private float getEraserRadiusPx() {
            return (eraserRadiusDp > 0f ? eraserRadiusDp : 16f) * getDisplayDensity();
        }

        private void clearSelectionInteraction() {
            activeSelectionAnnotation = null;
            activeSelectionHandle = "body";
            activeSelectionMode = "none";
            activeSelectionStartBounds = null;
            activeSelectionStartPoints = null;
            activeSelectionPageIndex = -1;
            activeSelectionHasMoved = false;
            activeSelectionDownX = 0f;
            activeSelectionDownY = 0f;
        }

        private void selectAnnotation(JSONObject annotation) {
            if (annotation == null) {
                selectedAnnotationId = null;
                invalidate();
                return;
            }

            selectedAnnotationId = annotation.optString("id", null);
            invalidate();
        }

        private JSONObject getSelectedAnnotation() {
            if (TextUtils.isEmpty(selectedAnnotationId)) {
                return null;
            }

            for (int i = draftAnnotations.size() - 1; i >= 0; i--) {
                JSONObject annotation = draftAnnotations.get(i);
                if (selectedAnnotationId.equals(annotation.optString("id", null))) {
                    return annotation;
                }
            }

            return null;
        }

        private void deleteAnnotation(JSONObject annotation) {
            if (annotation == null) {
                return;
            }

            String annotationId = annotation.optString("id", null);
            for (int i = draftAnnotations.size() - 1; i >= 0; i--) {
                JSONObject candidate = draftAnnotations.get(i);
                if (annotationId != null && annotationId.equals(candidate.optString("id", null))) {
                    draftAnnotations.remove(i);
                    for (int h = undoHistory.size() - 1; h >= 0; h--) {
                        UndoEntry entry = undoHistory.get(h);
                        if ("add".equals(entry.kind) && annotationId.equals(entry.annotationId)) {
                            undoHistory.remove(h);
                        }
                    }
                    clearSelectionInteraction();
                    notifyUndoState();
                    break;
                }
            }

            if (annotationId != null && annotationId.equals(selectedAnnotationId)) {
                selectedAnnotationId = null;
            }

            invalidate();
        }

        private RectF normalizedBoundsForAnnotation(JSONObject annotation) {
            if (annotation == null) {
                return null;
            }

            String type = annotation.optString("type", "");
            if ("ink".equals(type)) {
                JSONArray points = annotation.optJSONArray("points");
                if (points == null || points.length() == 0) {
                    return null;
                }

                float minX = Float.MAX_VALUE;
                float minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE;
                float maxY = -Float.MAX_VALUE;
                for (int i = 0; i < points.length(); i++) {
                    JSONObject point = points.optJSONObject(i);
                    if (point == null) {
                        continue;
                    }

                    float x = (float) point.optDouble("x", 0f);
                    float y = (float) point.optDouble("y", 0f);
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }

                if (minX == Float.MAX_VALUE || minY == Float.MAX_VALUE || maxX == -Float.MAX_VALUE || maxY == -Float.MAX_VALUE) {
                    return null;
                }

                return new RectF(minX, minY, maxX, maxY);
            }

            return null;
        }

        private JSONArray copyPointsForAnnotation(JSONObject annotation) {
            if (annotation == null || !"ink".equals(annotation.optString("type", ""))) {
                return null;
            }

            JSONArray points = annotation.optJSONArray("points");
            if (points == null) {
                return null;
            }

            try {
                return new JSONArray(points.toString());
            } catch (JSONException ignored) {
                return null;
            }
        }

        private void moveSelectedAnnotation(float deltaX, float deltaY) {
            if (activeSelectionAnnotation == null || activeSelectionStartBounds == null || activeSelectionPageIndex < 0) {
                return;
            }

            PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(activeSelectionPageIndex);
            if (pageRenderInfo == null) {
                return;
            }

            float scaledPageWidth = Math.max(1f, pageRenderInfo.width);
            float scaledPageHeight = Math.max(1f, pageRenderInfo.height);
            float normalizedDeltaX = deltaX / scaledPageWidth;
            float normalizedDeltaY = deltaY / scaledPageHeight;

            RectF newBounds = new RectF(
                activeSelectionStartBounds.left + normalizedDeltaX,
                activeSelectionStartBounds.top + normalizedDeltaY,
                activeSelectionStartBounds.right + normalizedDeltaX,
                activeSelectionStartBounds.bottom + normalizedDeltaY
            );

            setAnnotationFromNormalizedBounds(activeSelectionAnnotation, activeSelectionStartBounds, activeSelectionStartPoints, newBounds);
            invalidate();
        }

        private void resizeSelectedAnnotation(float deltaX, float deltaY) {
            if (activeSelectionAnnotation == null || activeSelectionStartBounds == null || activeSelectionPageIndex < 0) {
                return;
            }

            PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(activeSelectionPageIndex);
            if (pageRenderInfo == null) {
                return;
            }

            float scaledPageWidth = Math.max(1f, pageRenderInfo.width);
            float scaledPageHeight = Math.max(1f, pageRenderInfo.height);
            float normalizedDeltaX = deltaX / scaledPageWidth;
            float normalizedDeltaY = deltaY / scaledPageHeight;

            RectF newBounds = new RectF(
                activeSelectionStartBounds.left,
                activeSelectionStartBounds.top,
                Math.max(activeSelectionStartBounds.left + 0.01f, activeSelectionStartBounds.right + normalizedDeltaX),
                Math.max(activeSelectionStartBounds.top + 0.01f, activeSelectionStartBounds.bottom + normalizedDeltaY)
            );

            setAnnotationFromNormalizedBounds(activeSelectionAnnotation, activeSelectionStartBounds, activeSelectionStartPoints, newBounds);
            invalidate();
        }

        private void setAnnotationFromNormalizedBounds(JSONObject annotation, RectF startBounds, JSONArray startPoints, RectF newBounds) {
            if (annotation == null || newBounds == null) {
                return;
            }

            String type = annotation.optString("type", "");
            if ("ink".equals(type)) {
                if (startPoints == null || startBounds == null) {
                    return;
                }

                try {
                    JSONArray points = new JSONArray();
                    float startWidth = Math.max(0.001f, startBounds.width());
                    float startHeight = Math.max(0.001f, startBounds.height());
                    float newWidth = Math.max(0.001f, newBounds.width());
                    float newHeight = Math.max(0.001f, newBounds.height());

                    for (int i = 0; i < startPoints.length(); i++) {
                        JSONObject point = startPoints.optJSONObject(i);
                        if (point == null) {
                            continue;
                        }

                        float pointX = (float) point.optDouble("x", 0f);
                        float pointY = (float) point.optDouble("y", 0f);
                        float xRatio = (pointX - startBounds.left) / startWidth;
                        float yRatio = (pointY - startBounds.top) / startHeight;

                        JSONObject transformed = new JSONObject();
                        transformed.put("x", Math.min(1f, Math.max(0f, newBounds.left + (xRatio * newWidth))));
                        transformed.put("y", Math.min(1f, Math.max(0f, newBounds.top + (yRatio * newHeight))));
                        points.put(transformed);
                    }

                    annotation.put("points", points);
                } catch (JSONException ignored) {
                }

                return;
            }

        }

        private RectF resizeHandleRect(RectF rect) {
            float size = Math.max(18f, Math.min(rect.width(), rect.height()) * 0.18f);
            return new RectF(rect.right - size, rect.bottom - size, rect.right, rect.bottom);
        }

        private AnnotationSelectionHit hitTestAnnotation(float x, float y, boolean includeHandles) {
            if (PdfView.this.getPageCount() <= 0) {
                return null;
            }

            for (int i = draftAnnotations.size() - 1; i >= 0; i--) {
                JSONObject annotation = draftAnnotations.get(i);
                int pageIndex = annotation.optInt("page", 1) - 1;
                if (pageIndex < 0 || pageIndex >= PdfView.this.getPageCount()) {
                    continue;
                }

                RectF rect = viewRectForAnnotation(annotation, pageIndex);
                if (rect == null) {
                    continue;
                }

                RectF hitRect = new RectF(rect);
                hitRect.inset(-12f, -12f);
                if (!hitRect.contains(x, y)) {
                    continue;
                }

                String hitPart = "body";
                if (includeHandles && selectedAnnotationId != null && selectedAnnotationId.equals(annotation.optString("id", null)) && annotationSupportsResize(annotation) && resizeHandleRect(rect).contains(x, y)) {
                    hitPart = "resize";
                }

                return new AnnotationSelectionHit(annotation, pageIndex, rect, hitPart);
            }

            return null;
        }

        private final class AnnotationSelectionHit {
            final JSONObject annotation;
            final int pageIndex;
            final RectF rect;
            final String hitPart;

            AnnotationSelectionHit(JSONObject annotation, int pageIndex, RectF rect, String hitPart) {
                this.annotation = annotation;
                this.pageIndex = pageIndex;
                this.rect = rect;
                this.hitPart = hitPart;
            }
        }

        private void beginInk(AnnotationHit hit, float x, float y) {
            try {
                JSONObject annotation = new JSONObject();
                annotation.put("id", nextLocalAnnotationId());
                annotation.put("page", hit.pageIndex + 1);
                annotation.put("type", "ink");
                annotation.put("points", new JSONArray());
                JSONObject style = new JSONObject();
                style.put("color", inkColor);
                style.put("thickness", inkThickness);
                annotation.put("style", style);
                cancelInk();
                activeInkAnnotation = annotation;
                appendInkPoint(hit, x, y);
            } catch (JSONException ignored) {
            }
        }

        private void appendInkPoint(AnnotationHit hit, float x, float y) {
            if (activeInkAnnotation == null || inkReachedPageBoundary) {
                return;
            }

            // Freeze at the page edge; defer confirmation until ACTION_UP so
            // a later second pointer can still cancel the whole stroke.
            if (hit == null || hit.pageIndex + 1 != activeInkAnnotation.optInt("page", 1)) {
                inkReachedPageBoundary = true;
                return;
            }

            try {
                JSONArray points = activeInkAnnotation.optJSONArray("points");
                if (points == null) {
                    points = new JSONArray();
                    activeInkAnnotation.put("points", points);
                }

                PointF normalized = normalizedPointFor(hit, x, y);
                JSONObject point = new JSONObject();
                point.put("x", normalized.x);
                point.put("y", normalized.y);
                points.put(point);
                invalidate();
            } catch (JSONException ignored) {
            }
        }

        private void cancelInk() {
            activeInkAnnotation = null;
            inkReachedPageBoundary = false;
            invalidate();
        }

        private double pointToSegmentDistanceSq(double px, double py, double ax, double ay, double bx, double by) {
            double dx = bx - ax;
            double dy = by - ay;
            double lenSq = dx * dx + dy * dy;
            if (lenSq <= 1e-6) {
                double ex = px - ax;
                double ey = py - ay;
                return ex * ex + ey * ey;
            }
            double t = ((px - ax) * dx + (py - ay) * dy) / lenSq;
            t = Math.max(0.0, Math.min(1.0, t));
            double projX = ax + t * dx;
            double projY = ay + t * dy;
            double ex = px - projX;
            double ey = py - projY;
            return ex * ex + ey * ey;
        }

        private boolean clipSegmentToCircle(double ax, double ay, double bx, double by, double cx, double cy, double radius, double[] outRange) {
            double vx = bx - ax;
            double vy = by - ay;
            double ox = ax - cx;
            double oy = ay - cy;
            double aa = vx * vx + vy * vy;
            double rSq = radius * radius;
            if (aa <= 1e-12) {
                if (ox * ox + oy * oy <= rSq) {
                    outRange[0] = 0.0;
                    outRange[1] = 1.0;
                    return true;
                }
                return false;
            }
            double halfB = ox * vx + oy * vy;
            double c = ox * ox + oy * oy - rSq;
            double disc = halfB * halfB - aa * c;
            if (disc < 0.0) {
                return false;
            }
            double sqrtDisc = Math.sqrt(disc);
            double t0 = (-halfB - sqrtDisc) / aa;
            double t1 = (-halfB + sqrtDisc) / aa;
            double lo = Math.max(0.0, t0);
            double hi = Math.min(1.0, t1);
            if (lo > hi) {
                return false;
            }
            outRange[0] = lo;
            outRange[1] = hi;
            return true;
        }

        private boolean clipLinearSlab(double val0, double dVal, double minVal, double maxVal, double[] range) {
            if (Math.abs(dVal) <= 1e-12) {
                return val0 >= minVal && val0 <= maxVal;
            }
            double t1 = (minVal - val0) / dVal;
            double t2 = (maxVal - val0) / dVal;
            if (t1 > t2) {
                double tmp = t1;
                t1 = t2;
                t2 = tmp;
            }
            if (t1 > range[0]) { range[0] = t1; }
            if (t2 < range[1]) { range[1] = t2; }
            return range[0] <= range[1];
        }

        private boolean clipSegmentToCapsule(double ax, double ay, double bx, double by, double e0x, double e0y, double e1x, double e1y, double radius, double[] outRange, double[] tmpRange) {
            boolean hasHit = false;
            double enterT = 1.0;
            double exitT = 0.0;

            if (clipSegmentToCircle(ax, ay, bx, by, e0x, e0y, radius, tmpRange)) {
                hasHit = true;
                enterT = Math.min(enterT, tmpRange[0]);
                exitT = Math.max(exitT, tmpRange[1]);
            }

            double ex = e1x - e0x;
            double ey = e1y - e0y;
            double lenSq = ex * ex + ey * ey;
            if (lenSq > 1e-12) {
                if (clipSegmentToCircle(ax, ay, bx, by, e1x, e1y, radius, tmpRange)) {
                    hasHit = true;
                    enterT = Math.min(enterT, tmpRange[0]);
                    exitT = Math.max(exitT, tmpRange[1]);
                }

                double len = Math.sqrt(lenSq);
                double ux = ex / len;
                double uy = ey / len;
                double nx = -uy;
                double ny = ux;

                double vx = bx - ax;
                double vy = by - ay;
                double ox = ax - e0x;
                double oy = ay - e0y;

                double s0 = ox * ux + oy * uy;
                double ds = vx * ux + vy * uy;
                double h0 = ox * nx + oy * ny;
                double dh = vx * nx + vy * ny;

                tmpRange[0] = 0.0;
                tmpRange[1] = 1.0;
                if (clipLinearSlab(s0, ds, 0.0, len, tmpRange) &&
                    clipLinearSlab(h0, dh, -radius, radius, tmpRange)) {
                    hasHit = true;
                    enterT = Math.min(enterT, tmpRange[0]);
                    exitT = Math.max(exitT, tmpRange[1]);
                }
            }

            if (!hasHit) {
                return false;
            }

            final double eps = 1e-5;
            if (exitT - enterT <= eps && enterT > eps && exitT < 1.0 - eps) {
                return false;
            }

            outRange[0] = enterT;
            outRange[1] = exitT;
            return true;
        }

        private void appendNormalizedPoint(java.util.ArrayList<double[]> points, double x, double y) {
            if (!points.isEmpty()) {
                double[] last = points.get(points.size() - 1);
                double dx = last[0] - x;
                double dy = last[1] - y;
                if (dx * dx + dy * dy <= 1e-14) {
                    return;
                }
            }
            points.add(new double[] { x, y });
        }

        private double viewLengthForNormalizedPoints(java.util.ArrayList<double[]> points, PageRenderInfo pageRenderInfo) {
            if (points.size() < 2 || pageRenderInfo == null) {
                return 0.0;
            }
            double total = 0.0;
            double prevX = pageRenderInfo.left + (points.get(0)[0] * pageRenderInfo.width);
            double prevY = pageRenderInfo.top + (points.get(0)[1] * pageRenderInfo.height);
            for (int i = 1; i < points.size(); i++) {
                double currX = pageRenderInfo.left + (points.get(i)[0] * pageRenderInfo.width);
                double currY = pageRenderInfo.top + (points.get(i)[1] * pageRenderInfo.height);
                total += Math.hypot(currX - prevX, currY - prevY);
                prevX = currX;
                prevY = currY;
            }
            return total;
        }

        private void applyEraserSegment(float startX, float startY, float endX, float endY) {
            if (PdfView.this.getPageCount() <= 0 || eraserWorkingAnnotations == null || eraserWorkingAnnotations.isEmpty()) {
                return;
            }

            float radiusPx = getEraserRadiusPx();
            float minFragmentPx = getDisplayDensity();
            float segMinX = Math.min(startX, endX);
            float segMaxX = Math.max(startX, endX);
            float segMinY = Math.min(startY, endY);
            float segMaxY = Math.max(startY, endY);
            final double eps = 1e-5;
            double[] clipRange = new double[2];
            double[] tmpRange = new double[2];

            java.util.ArrayList<JSONObject> nextWorking = new java.util.ArrayList<>(eraserWorkingAnnotations.size());

            for (JSONObject annotation : eraserWorkingAnnotations) {
                if (!"ink".equals(annotation.optString("type", ""))) {
                    nextWorking.add(annotation);
                    continue;
                }

                int pageIndex = annotation.optInt("page", 1) - 1;
                if (pageIndex < 0 || pageIndex >= PdfView.this.getPageCount()) {
                    nextWorking.add(annotation);
                    continue;
                }

                PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(pageIndex);
                if (pageRenderInfo == null) {
                    nextWorking.add(annotation);
                    continue;
                }

                float strokeWidth = Math.max(1f, (float) styleFor(annotation).optDouble("thickness", 2.0));
                float threshold = radiusPx + (strokeWidth / 2f);

                float pageMinX = pageRenderInfo.left - threshold;
                float pageMaxX = pageRenderInfo.left + pageRenderInfo.width + threshold;
                float pageMinY = pageRenderInfo.top - threshold;
                float pageMaxY = pageRenderInfo.top + pageRenderInfo.height + threshold;
                if (segMaxX < pageMinX || segMinX > pageMaxX || segMaxY < pageMinY || segMinY > pageMaxY) {
                    nextWorking.add(annotation);
                    continue;
                }

                JSONArray points = annotation.optJSONArray("points");
                if (points == null || points.length() == 0) {
                    nextWorking.add(annotation);
                    continue;
                }

                // Broadphase AABB over stroke points in view space.
                float minX = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE;
                float minY = Float.MAX_VALUE;
                float maxY = -Float.MAX_VALUE;
                int validCount = 0;
                double firstViewX = 0.0;
                double firstViewY = 0.0;
                for (int i = 0; i < points.length(); i++) {
                    JSONObject point = points.optJSONObject(i);
                    if (point == null) {
                        continue;
                    }
                    float vx = pageRenderInfo.left + ((float) point.optDouble("x", 0.0) * pageRenderInfo.width);
                    float vy = pageRenderInfo.top + ((float) point.optDouble("y", 0.0) * pageRenderInfo.height);
                    if (validCount == 0) {
                        firstViewX = vx;
                        firstViewY = vy;
                    }
                    validCount++;
                    minX = Math.min(minX, vx);
                    maxX = Math.max(maxX, vx);
                    minY = Math.min(minY, vy);
                    maxY = Math.max(maxY, vy);
                }

                if (validCount == 0 ||
                    segMaxX < minX - threshold || segMinX > maxX + threshold ||
                    segMaxY < minY - threshold || segMinY > maxY + threshold) {
                    nextWorking.add(annotation);
                    continue;
                }

                if (validCount == 1) {
                    if (pointToSegmentDistanceSq(firstViewX, firstViewY, startX, startY, endX, endY) <= (double) threshold * (double) threshold) {
                        eraserDidModify = true;
                    } else {
                        nextWorking.add(annotation);
                    }
                    continue;
                }

                boolean strokeModified = false;
                java.util.ArrayList<java.util.ArrayList<double[]>> resultPolylines = new java.util.ArrayList<>();
                java.util.ArrayList<double[]> currentPoints = new java.util.ArrayList<>();

                boolean hasPrev = false;
                double prevNormX = 0.0;
                double prevNormY = 0.0;
                double prevViewX = 0.0;
                double prevViewY = 0.0;

                for (int i = 0; i < points.length(); i++) {
                    JSONObject point = points.optJSONObject(i);
                    if (point == null) {
                        continue;
                    }
                    double currNormX = point.optDouble("x", 0.0);
                    double currNormY = point.optDouble("y", 0.0);
                    double currViewX = pageRenderInfo.left + (currNormX * pageRenderInfo.width);
                    double currViewY = pageRenderInfo.top + (currNormY * pageRenderInfo.height);
                    if (!hasPrev) {
                        prevNormX = currNormX;
                        prevNormY = currNormY;
                        prevViewX = currViewX;
                        prevViewY = currViewY;
                        hasPrev = true;
                        continue;
                    }

                    boolean hit = clipSegmentToCapsule(prevViewX, prevViewY, currViewX, currViewY, startX, startY, endX, endY, threshold, clipRange, tmpRange);
                    if (!hit) {
                        appendNormalizedPoint(currentPoints, prevNormX, prevNormY);
                        appendNormalizedPoint(currentPoints, currNormX, currNormY);
                    } else {
                        strokeModified = true;
                        double tEnter = clipRange[0];
                        double tExit = clipRange[1];
                        if (tEnter > eps) {
                            double enterX = prevNormX + (currNormX - prevNormX) * tEnter;
                            double enterY = prevNormY + (currNormY - prevNormY) * tEnter;
                            appendNormalizedPoint(currentPoints, prevNormX, prevNormY);
                            appendNormalizedPoint(currentPoints, enterX, enterY);
                        }
                        if (currentPoints.size() >= 2) {
                            resultPolylines.add(currentPoints);
                        }
                        currentPoints = new java.util.ArrayList<>();

                        if (tExit < 1.0 - eps) {
                            double exitX = prevNormX + (currNormX - prevNormX) * tExit;
                            double exitY = prevNormY + (currNormY - prevNormY) * tExit;
                            appendNormalizedPoint(currentPoints, exitX, exitY);
                            appendNormalizedPoint(currentPoints, currNormX, currNormY);
                        }
                    }

                    prevNormX = currNormX;
                    prevNormY = currNormY;
                    prevViewX = currViewX;
                    prevViewY = currViewY;
                }
                if (currentPoints.size() >= 2) {
                    resultPolylines.add(currentPoints);
                }

                if (!strokeModified) {
                    nextWorking.add(annotation);
                    continue;
                }

                eraserDidModify = true;
                JSONObject style = annotation.optJSONObject("style");
                int pageNumber = annotation.optInt("page", 1);
                for (java.util.ArrayList<double[]> polyline : resultPolylines) {
                    if (viewLengthForNormalizedPoints(polyline, pageRenderInfo) < minFragmentPx) {
                        continue;
                    }
                    try {
                        JSONObject fragment = new JSONObject();
                        fragment.put("id", nextLocalAnnotationId());
                        fragment.put("page", pageNumber);
                        fragment.put("type", "ink");
                        JSONArray fragmentPoints = new JSONArray();
                        for (double[] pt : polyline) {
                            JSONObject ptObj = new JSONObject();
                            ptObj.put("x", pt[0]);
                            ptObj.put("y", pt[1]);
                            fragmentPoints.put(ptObj);
                        }
                        fragment.put("points", fragmentPoints);
                        if (style != null) {
                            fragment.put("style", new JSONObject(style.toString()));
                        }
                        nextWorking.add(fragment);
                    } catch (JSONException ignored) {
                    }
                }
            }

            eraserWorkingAnnotations = nextWorking;
        }

        private void beginEraser(float x, float y) {
            if (!annotationModeEnabled || !editable || !supported || !"eraser".equals(tool)) {
                return;
            }
            cancelEraser();
            isErasing = true;
            eraserDidModify = false;
            eraserWorkingAnnotations = new java.util.ArrayList<>(draftAnnotations);
            eraserLastX = x;
            eraserLastY = y;
            eraserCurrentX = x;
            eraserCurrentY = y;
            applyEraserSegment(x, y, x, y);
            invalidate();
        }

        private void moveEraser(float x, float y) {
            if (!annotationModeEnabled || !editable || !supported || !"eraser".equals(tool)) {
                cancelEraser();
                return;
            }
            if (!isErasing) {
                return;
            }
            applyEraserSegment(eraserLastX, eraserLastY, x, y);
            eraserLastX = x;
            eraserLastY = y;
            eraserCurrentX = x;
            eraserCurrentY = y;
            invalidate();
        }

        private void endEraser() {
            if (!annotationModeEnabled || !editable || !supported || !"eraser".equals(tool)) {
                cancelEraser();
                return;
            }
            if (!isErasing) {
                return;
            }

            java.util.ArrayList<JSONObject> committed = eraserWorkingAnnotations;
            boolean didModify = eraserDidModify;
            isErasing = false;
            eraserDidModify = false;
            eraserWorkingAnnotations = null;

            if (!didModify || committed == null) {
                invalidate();
                return;
            }

            java.util.HashSet<String> afterIds = new java.util.HashSet<>(committed.size());
            for (JSONObject annotation : committed) {
                String annotationId = annotation.optString("id", "");
                if (!annotationId.isEmpty()) {
                    afterIds.add(annotationId);
                }
            }

            java.util.HashSet<String> beforeIds = new java.util.HashSet<>(draftAnnotations.size());
            java.util.ArrayList<RemovedAnnotation> removedItems = new java.util.ArrayList<>();
            for (int i = 0; i < draftAnnotations.size(); i++) {
                JSONObject annotation = draftAnnotations.get(i);
                String annotationId = annotation.optString("id", "");
                if (!annotationId.isEmpty()) {
                    beforeIds.add(annotationId);
                }
                if (annotationId.isEmpty() || !afterIds.contains(annotationId)) {
                    removedItems.add(new RemovedAnnotation(i, annotation));
                    if (annotationId.equals(selectedAnnotationId)) {
                        selectedAnnotationId = null;
                    }
                }
            }

            java.util.ArrayList<String> addedIds = new java.util.ArrayList<>();
            for (JSONObject annotation : committed) {
                String annotationId = annotation.optString("id", "");
                if (!annotationId.isEmpty() && !beforeIds.contains(annotationId)) {
                    addedIds.add(annotationId);
                }
            }

            if (removedItems.isEmpty() && addedIds.isEmpty()) {
                invalidate();
                return;
            }

            draftAnnotations.clear();
            draftAnnotations.addAll(committed);
            undoHistory.add(new UndoEntry("erase", null, removedItems, addedIds));
            invalidate();
            notifyUndoState();
            PdfView.this.notifyOnChangeWithMessage("eraseEnd|" + removedItems.size());
        }

        private void cancelEraser() {
            boolean wasErasing = isErasing || eraserWorkingAnnotations != null;
            isErasing = false;
            eraserDidModify = false;
            eraserWorkingAnnotations = null;
            if (wasErasing) {
                invalidate();
            }
        }

        private void notifyUndoState() {
            PdfView.this.notifyOnChangeWithMessage("annotationUndoStateChanged|" + !undoHistory.isEmpty());
        }

        void resetInkHistory() {
            cancelInk();
            cancelEraser();
            undoHistory.clear();
            notifyUndoState();
        }

        void undoLastInkStroke() {
            if (!annotationModeEnabled || !editable || !supported || activeInkAnnotation != null || isErasing) { return; }
            while (!undoHistory.isEmpty()) {
                UndoEntry entry = undoHistory.remove(undoHistory.size() - 1);
                if ("add".equals(entry.kind)) {
                    String id = entry.annotationId;
                    int removeIndex = -1;
                    for (int i = 0; i < draftAnnotations.size(); i++) {
                        if (id != null && id.equals(draftAnnotations.get(i).optString("id", null))) {
                            removeIndex = i;
                            break;
                        }
                    }
                    if (removeIndex >= 0) {
                        draftAnnotations.remove(removeIndex);
                        if (id != null && id.equals(selectedAnnotationId)) {
                            selectedAnnotationId = null;
                        }
                        clearSelectionInteraction();
                        invalidate();
                        notifyUndoState();
                        return;
                    }
                } else if ("erase".equals(entry.kind)) {
                    boolean changed = false;
                    if (entry.addedIds != null && !entry.addedIds.isEmpty()) {
                        java.util.HashSet<String> addedSet = new java.util.HashSet<>(entry.addedIds);
                        for (int i = draftAnnotations.size() - 1; i >= 0; i--) {
                            String existingId = draftAnnotations.get(i).optString("id", "");
                            if (!existingId.isEmpty() && addedSet.contains(existingId)) {
                                draftAnnotations.remove(i);
                                if (existingId.equals(selectedAnnotationId)) {
                                    selectedAnnotationId = null;
                                }
                                changed = true;
                            }
                        }
                    }
                    if (entry.removedItems != null) {
                        for (RemovedAnnotation item : entry.removedItems) {
                            String id = item.annotation.optString("id", "");
                            boolean alreadyPresent = false;
                            for (JSONObject existing : draftAnnotations) {
                                if (!id.isEmpty() && id.equals(existing.optString("id", ""))) {
                                    alreadyPresent = true;
                                    break;
                                }
                            }
                            if (alreadyPresent) { continue; }
                            int targetIndex = Math.max(0, Math.min(item.index, draftAnnotations.size()));
                            draftAnnotations.add(targetIndex, item.annotation);
                            changed = true;
                        }
                    }
                    if (changed) {
                        clearSelectionInteraction();
                        invalidate();
                        notifyUndoState();
                        return;
                    }
                }
            }
            notifyUndoState();
        }

        private void endInk() {
            if (activeInkAnnotation == null) {
                return;
            }
            draftAnnotations.add(activeInkAnnotation);
            undoHistory.add(new UndoEntry("add", activeInkAnnotation.optString("id"), null, null));
            activeInkAnnotation = null;
            invalidate();
            notifyUndoState();
            PdfView.this.notifyOnChangeWithMessage("strokeEnd");
        }

        private AnnotationHit hitTest(float x, float y) {
            if (PdfView.this.getPageCount() <= 0) {
                return null;
            }

            for (int i = 0; i < PdfView.this.getPageCount(); i++) {
                PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(i);
                if (pageRenderInfo == null) {
                    continue;
                }

                if (x >= pageRenderInfo.left &&
                    x <= pageRenderInfo.left + pageRenderInfo.width &&
                    y >= pageRenderInfo.top &&
                    y <= pageRenderInfo.top + pageRenderInfo.height) {
                    return new AnnotationHit(i, pageRenderInfo);
                }
            }

            return null;
        }

        private PointF normalizedPointFor(AnnotationHit hit, float x, float y) {
            PageRenderInfo pageRenderInfo = hit.pageRenderInfo;
            float pageX = x - pageRenderInfo.left;
            float pageY = y - pageRenderInfo.top;
            return new PointF(
                pageX / Math.max(1f, pageRenderInfo.width),
                pageY / Math.max(1f, pageRenderInfo.height)
            );
        }

        private PointF viewPointForNormalizedPoint(int pageIndex, float normalizedX, float normalizedY) {
            PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(pageIndex);
            if (pageRenderInfo == null) {
                return new PointF();
            }

            return new PointF(
                pageRenderInfo.left + (normalizedX * pageRenderInfo.width),
                pageRenderInfo.top + (normalizedY * pageRenderInfo.height)
            );
        }

        private RectF viewRectForAnnotation(JSONObject annotation, int pageIndex) {
            String type = annotation.optString("type", "");
            if (!"ink".equals(type)) {
                return null;
            }

            PageRenderInfo pageRenderInfo = PdfView.this.getPageRenderInfo(pageIndex);
            if (pageRenderInfo == null) {
                return null;
            }

            if ("ink".equals(type)) {
                JSONArray points = annotation.optJSONArray("points");
                if (points == null || points.length() == 0) {
                    return null;
                }

                float minX = Float.MAX_VALUE;
                float minY = Float.MAX_VALUE;
                float maxX = -Float.MAX_VALUE;
                float maxY = -Float.MAX_VALUE;
                for (int i = 0; i < points.length(); i++) {
                    JSONObject point = points.optJSONObject(i);
                    if (point == null) {
                        continue;
                    }

                    float pointX = (float) point.optDouble("x", 0f);
                    float pointY = (float) point.optDouble("y", 0f);
                    minX = Math.min(minX, pointX);
                    minY = Math.min(minY, pointY);
                    maxX = Math.max(maxX, pointX);
                    maxY = Math.max(maxY, pointY);
                }

                if (minX == Float.MAX_VALUE || minY == Float.MAX_VALUE || maxX == -Float.MAX_VALUE || maxY == -Float.MAX_VALUE) {
                    return null;
                }

                float left = pageRenderInfo.left + (minX * pageRenderInfo.width);
                float top = pageRenderInfo.top + (minY * pageRenderInfo.height);
                float right = pageRenderInfo.left + (maxX * pageRenderInfo.width);
                float bottom = pageRenderInfo.top + (maxY * pageRenderInfo.height);
                return new RectF(Math.min(left, right), Math.min(top, bottom), Math.max(left, right), Math.max(top, bottom));
            }

            return null;
        }

        private JSONObject styleFor(JSONObject annotation) {
            JSONObject style = annotation.optJSONObject("style");
            return style == null ? new JSONObject() : style;
        }

        private boolean annotationSupportsResize(JSONObject annotation) {
            String type = annotation.optString("type", "");
            return "ink".equals(type);
        }

        private int annotationColor(JSONObject annotation, int fallback) {
            String color = styleFor(annotation).optString("color", null);
            if (TextUtils.isEmpty(color)) {
                return fallback;
            }

            try {
                // Support CSS-standard #RRGGBBAA (alpha last) in addition to #RRGGBB
                if (color.startsWith("#") && color.length() == 9) {
                    int r = Integer.parseInt(color.substring(1, 3), 16);
                    int g = Integer.parseInt(color.substring(3, 5), 16);
                    int b = Integer.parseInt(color.substring(5, 7), 16);
                    int a = Integer.parseInt(color.substring(7, 9), 16);
                    return Color.argb(a, r, g, b);
                }
                return Color.parseColor(color);
            } catch (IllegalArgumentException ex) {
                return fallback;
            }
        }

        private String nextLocalAnnotationId() {
            return "local-" + java.util.UUID.randomUUID().toString();
        }

        private final class AnnotationHit {
            final int pageIndex;
            final PageRenderInfo pageRenderInfo;

            AnnotationHit(int pageIndex, PageRenderInfo pageRenderInfo) {
                this.pageIndex = pageIndex;
                this.pageRenderInfo = pageRenderInfo;
            }
        }
    }

    /**
     * @see https://github.com/barteksc/AndroidPdfViewer/blob/master/android-pdf-viewer/src/main/java/com/github/barteksc/pdfviewer/link/DefaultLinkHandler.java
     */
    public void handleLinkEvent(LinkTapEvent event) {
        String uri = event.getLink().getUri();
        Integer page = event.getLink().getDestPageIdx();
        if (uri != null && !uri.isEmpty()) {
            handleUri(uri);
        } else if (page != null) {
            handlePage(page);
        }
    }

    /**
     * @see https://github.com/barteksc/AndroidPdfViewer/blob/master/android-pdf-viewer/src/main/java/com/github/barteksc/pdfviewer/link/DefaultLinkHandler.java
     */
    private void handleUri(String uri) {
        WritableMap event = Arguments.createMap();
        event.putString("message", "linkPressed|"+uri);

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }

//        ReactContext reactContext = (ReactContext)this.getContext();
//        reactContext.getJSModule(RCTEventEmitter.class).receiveEvent(
//            this.getId(),
//            "topChange",
//            event
//        );
    }

    /**
     * @see https://github.com/barteksc/AndroidPdfViewer/blob/master/android-pdf-viewer/src/main/java/com/github/barteksc/pdfviewer/link/DefaultLinkHandler.java
     */
    private void handlePage(int page) {
        this.jumpTo(page);
    }

    public void undoLastInkStroke() {
        if (annotationOverlayView != null) { annotationOverlayView.undoLastInkStroke(); }
    }

    public void saveAnnotations() {
        if (annotationOverlayView != null) {

            notifyOnChangeWithMessage("annotationSaveComplete|" + annotationOverlayView.serializeDocument());
            return;
        }

        notifyOnChangeWithMessage("annotationSaveError|Annotation overlay unavailable");
    }

    public void deleteSelectedAnnotation() {
        if (annotationOverlayView != null) {
            annotationOverlayView.deleteSelectedAnnotation();
        }
    }

    public void deleteAllAnnotations() {
        if (annotationOverlayView != null) {
            annotationOverlayView.deleteAllAnnotations();
        }
    }

    private void showLog(final String str) {
        Log.d("PdfView", str);
    }

    private Uri getURI(final String uri) {
        Uri parsed = Uri.parse(uri);

        if (parsed.getScheme() == null || parsed.getScheme().isEmpty()) {
          return Uri.fromFile(new File(uri));
        }
        return parsed;
    }

    private void setTouchesEnabled(final boolean enabled) {
        setTouchesEnabled(this, enabled);
    }

    private static void setTouchesEnabled(View v, final boolean enabled) {
        if (enabled) {
            v.setOnTouchListener(null);
        } else {
            v.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    return true;
                }
            });
        }

        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                setTouchesEnabled(child, enabled);
            }
        }
    }

    // Autoscroll methods

    public void startAutoScroll(float dpPerSecond, long resumeDelayMs) {
        // Convert dp to physical pixels so scroll speed is consistent across screen densities
        float density = getResources().getDisplayMetrics().density;
        this.autoScrollPixels = dpPerSecond * density;
        this.autoScrollResumeDelay = resumeDelayMs;
        this.isAutoScrolling = true;
        this.lastFrameTimeNanos = 0;
        // Capture current position into float accumulator so doFrame never reads back
        // the rendering-quantised offset from getCurrentYOffset().
        this.accumulatedScrollOffset = -getCurrentYOffset(); // getCurrentYOffset() is negative

        if (autoScrollFrameCallback == null) {
            autoScrollFrameCallback = new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (!isAutoScrolling || isUserTouching) {
                        lastFrameTimeNanos = 0;
                        return;
                    }

                    // Skip first frame to establish baseline timestamp
                    if (lastFrameTimeNanos == 0) {
                        lastFrameTimeNanos = frameTimeNanos;
                        Choreographer.getInstance().postFrameCallback(this);
                        return;
                    }

                    float elapsedSeconds = (frameTimeNanos - lastFrameTimeNanos) / 1_000_000_000f;
                    lastFrameTimeNanos = frameTimeNanos;

                    // Accumulate into our own float – do NOT read getCurrentYOffset() back.
                    // barteksc may snap the rendered position to pixel boundaries; re-reading
                    // that snapped value each frame loses the fractional part and makes low
                    // speeds (< ~20 px/s) invisible.
                    accumulatedScrollOffset += autoScrollPixels * elapsedSeconds;

                    if (RNPdfAutoScroll.scrollTo(PdfView.this, accumulatedScrollOffset)) {
                        stopAutoScroll();
                        dispatchAutoScrollEndEvent();
                        return;
                    }

                    Choreographer.getInstance().postFrameCallback(this);
                }
            };
        }

        if (autoScrollResumeRunnable == null) {
            autoScrollResumeRunnable = new Runnable() {
                @Override
                public void run() {
                    if (isAutoScrolling && !isUserTouching) {
                        lastFrameTimeNanos = 0;
                        // Re-sync accumulator after user may have scrolled manually during pause.
                        accumulatedScrollOffset = -getCurrentYOffset();
                        Choreographer.getInstance().postFrameCallback(autoScrollFrameCallback);
                    }
                }
            };
        }

        Choreographer.getInstance().removeFrameCallback(autoScrollFrameCallback);
        Choreographer.getInstance().postFrameCallback(autoScrollFrameCallback);
    }

    public void stopAutoScroll() {
        this.isAutoScrolling = false;
        this.lastFrameTimeNanos = 0;
        if (autoScrollFrameCallback != null) {
            Choreographer.getInstance().removeFrameCallback(autoScrollFrameCallback);
        }
        if (autoScrollResumeHandler != null && autoScrollResumeRunnable != null) {
            autoScrollResumeHandler.removeCallbacks(autoScrollResumeRunnable);
        }
    }

    private void scheduleAutoScrollResume() {
        autoScrollResumeHandler.removeCallbacks(autoScrollResumeRunnable);
        autoScrollResumeHandler.postDelayed(autoScrollResumeRunnable, autoScrollResumeDelay);
    }

    private void dispatchAutoScrollEndEvent() {
        WritableMap event = Arguments.createMap();
        event.putString("message", "autoScrollEnd");

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }
    }

    private void dispatchPageTurnEvent(String direction, int nextPage, int pageCount, String source) {
        WritableMap event = Arguments.createMap();
        event.putString("message", "pageTurn|" + direction + "|" + nextPage + "|" + pageCount + "|" + source);

        ThemedReactContext context = (ThemedReactContext) getContext();
        EventDispatcher dispatcher = UIManagerHelper.getEventDispatcherForReactTag(context, getId());
        int surfaceId = UIManagerHelper.getSurfaceId(this);

        TopChangeEvent tce = new TopChangeEvent(surfaceId, getId(), event);

        if (dispatcher != null) {
            dispatcher.dispatchEvent(tce);
        }
    }

    private String getPageTurnDirectionForKeyCode(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_NAVIGATE_PREVIOUS:
            case KeyEvent.KEYCODE_BUTTON_L1:
                return "previous";
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_NAVIGATE_NEXT:
            case KeyEvent.KEYCODE_BUTTON_R1:
                return "next";
            default:
                return null;
        }
    }
}
